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

import android.app.ActivityThread;
import android.app.people.EntityId;
import android.content.Context;
import android.content.pm.ShortcutId;
import android.content.pm.UserPackage;
import android.util.LongSparseArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Map;
import java.util.Set;

@SmallTest
@RunWith(AndroidJUnit4.class)
public final class EntityLinkageManagerTest {

    private static final long CONTACT_ID1 = 1L;
    private static final long CONTACT_ID2 = 2L;

    private static final String NAME1 = "name1";
    private static final String NAME2 = "name2";
    private static final String NAME3 = "name3";
    private static final String EMAIL1 = "u1@gmail.com";
    private static final String EMAIL2 = "u2@gmail.com";
    private static final String PHONE1 = "+11111111111";

    private static final String GMAIL_PKG_NAME = "com.google.android.gm";
    private static final String SHORTCUT_ID1 = "shortcut-id1";
    private static final String SHORTCUT_ID2 = "shortcut-id2";

    private Context mSystemContext;
    private EntityEdgeDbHelper mDbHelper;
    private EntityLinkageManager mManager;

    // Class-level variables matching EntityIdMapperTest style
    private UserPackage mAppId1;
    private UserPackage mAppIdGmail;
    private ShortcutId mShortcutSid1;
    private ShortcutId mShortcutSid2;

    private EntityId mContactEid1;
    private EntityId mContactEid2;
    private EntityId mShortcutEid1;
    private EntityId mShortcutEid2;
    private EntityId mAppEid1;
    private EntityId mAppEidGmail;
    private EntityId mNameEid1;
    private EntityId mNameEid2;
    private EntityId mNameEid3;
    private EntityId mEmailEid1;
    private EntityId mPhoneEid1;

    @Before
    public void setUp() {
        mSystemContext = ActivityThread.currentSystemContext();
        int userId = mSystemContext.getUserId();

        mAppId1 = UserPackage.of(userId, "com.google.pwm.test1");
        mAppIdGmail = UserPackage.of(userId, GMAIL_PKG_NAME);
        mShortcutSid1 = new ShortcutId(mAppId1, SHORTCUT_ID1);
        mShortcutSid2 = new ShortcutId(mAppIdGmail, SHORTCUT_ID2);

        mContactEid1 = EntityId.contactId(CONTACT_ID1);
        mContactEid2 = EntityId.contactId(CONTACT_ID2);
        mShortcutEid1 = EntityId.shortcutId(mShortcutSid1);
        mShortcutEid2 = EntityId.shortcutId(mShortcutSid2);
        mAppEid1 = EntityId.userPackage(mAppId1);
        mAppEidGmail = EntityId.userPackage(mAppIdGmail);
        mNameEid1 = EntityId.name(NAME1);
        mNameEid2 = EntityId.name(NAME2);
        mNameEid3 = EntityId.name(NAME3);
        mEmailEid1 = EntityId.emailAddress(EMAIL1);
        mPhoneEid1 = EntityId.phoneNumber(PHONE1);

        mDbHelper = new EntityEdgeDbHelper(mSystemContext, /* dbPath= */ null);
        mManager = new EntityLinkageManager(mSystemContext, mDbHelper);
    }

    @After
    public void tearDown() {
        mDbHelper.close();
    }

    @Test
    public void testGetEntityLinkages() {
        mDbHelper.writableTransaction(
                db -> {
                    mDbHelper.onCreate(db);

                    // Populates Contacts
                    LongSparseArray<Set<EntityField>> contacts = new LongSparseArray<>();
                    contacts.put(
                            CONTACT_ID1,
                            Set.of(
                                    new EntityField(EntityId.TYPE_NAME, NAME1),
                                    new EntityField(EntityId.TYPE_PHONE_NUMBER, PHONE1)));
                    contacts.put(CONTACT_ID2, Set.of(new EntityField(EntityId.TYPE_NAME, NAME2)));
                    EntityEdgeDbHelper.insertContacts(db, contacts);

                    // Populates Shortcuts
                    Map<String, Map<String, Set<String>>> shortcuts =
                            Map.of(
                                    "com.google.pwm.test1",
                                    Map.of(SHORTCUT_ID1, Set.of(NAME3, PHONE1)));
                    EntityEdgeDbHelper.insertShortcuts(db, shortcuts);
                    return null;
                });

        // Test querying CONTACT_EID1, SHORTCUT_EID1, or PHONE_EID1: they should resolve same merged
        // map
        EntityId[] queryIds = {mContactEid1, mShortcutEid1, mPhoneEid1};
        for (EntityId queryId : queryIds) {
            EntityIdMapper mapper = mManager.getEntityLinkages(Set.of(queryId), Set.of());

            // Assert Contact 1 native fields
            assertThat(mapper.getTargetIds(mContactEid1, EntityId.TYPE_NAME))
                    .containsExactly(mNameEid1);
            assertThat(mapper.getTargetIds(mContactEid1, EntityId.TYPE_PHONE_NUMBER))
                    .containsExactly(mPhoneEid1);

            // Assert Shortcut 1 resolved packages and fields
            assertThat(mapper.getTargetIds(mShortcutEid1, EntityId.TYPE_USER_PACKAGE))
                    .containsExactly(mAppEid1);
            assertThat(mapper.getTargetIds(mShortcutEid1, EntityId.TYPE_NAME))
                    .containsExactly(mNameEid3, mNameEid1);
            assertThat(mapper.getTargetIds(mShortcutEid1, EntityId.TYPE_PHONE_NUMBER))
                    .containsExactly(mPhoneEid1);

            // Assert cross-hop linkages
            assertThat(mapper.getTargetIds(mPhoneEid1, EntityId.TYPE_CONTACT_ID))
                    .containsExactly(mContactEid1);
            assertThat(mapper.getTargetIds(mPhoneEid1, EntityId.TYPE_SHORTCUT_ID))
                    .containsExactly(mShortcutEid1);
        }

        // Test querying CONTACT_EID2 or NAME_EID2: they should resolve contact 2 only
        EntityId[] queryIds2 = {mContactEid2, mNameEid2};
        for (EntityId queryId : queryIds2) {
            EntityIdMapper mapper = mManager.getEntityLinkages(Set.of(queryId), Set.of());
            assertThat(mapper.getTargetIds(mContactEid2, EntityId.TYPE_NAME))
                    .containsExactly(mNameEid2);
            assertThat(mapper.getTargetIds(mNameEid2, EntityId.TYPE_CONTACT_ID))
                    .containsExactly(mContactEid2);
            assertThat(mapper.getTargetIds(mContactEid1, EntityId.TYPE_NAME)).isEmpty();
        }
    }

    @Test
    public void testGetEntityLinkages_emptyLookupKeySet() {
        EntityIdMapper mapper = mManager.getEntityLinkages(Set.of(), Set.of());
        assertThat(mapper.isEmpty()).isTrue();
    }

    @Test
    public void testGetEntityLinkages_singleEntityTypeNeeded() {
        mDbHelper.writableTransaction(
                db -> {
                    mDbHelper.onCreate(db);
                    // Populates Contacts
                    LongSparseArray<Set<EntityField>> contacts = new LongSparseArray<>();
                    contacts.put(
                            CONTACT_ID1,
                            Set.of(
                                    new EntityField(EntityId.TYPE_NAME, NAME1),
                                    new EntityField(EntityId.TYPE_PHONE_NUMBER, PHONE1)));
                    contacts.put(CONTACT_ID2, Set.of(new EntityField(EntityId.TYPE_NAME, NAME2)));
                    EntityEdgeDbHelper.insertContacts(db, contacts);

                    // Populates Shortcuts
                    Map<String, Map<String, Set<String>>> shortcuts =
                            Map.of(
                                    "com.google.pwm.test1",
                                    Map.of(SHORTCUT_ID1, Set.of(NAME3, PHONE1)));
                    EntityEdgeDbHelper.insertShortcuts(db, shortcuts);
                    return null;
                });

        EntityIdMapper mapper1 =
                mManager.getEntityLinkages(
                        Set.of(mContactEid1, mContactEid2), Set.of(EntityId.TYPE_CONTACT_ID));
        assertThat(mapper1.isEmpty()).isTrue();

        EntityIdMapper mapper2 =
                mManager.getEntityLinkages(
                        Set.of(mShortcutEid1, mShortcutEid2), Set.of(EntityId.TYPE_SHORTCUT_ID));
        assertThat(mapper2.isEmpty()).isTrue();

        EntityIdMapper mapper3 =
                mManager.getEntityLinkages(
                        Set.of(mAppEid1, mAppEidGmail), Set.of(EntityId.TYPE_USER_PACKAGE));
        assertThat(mapper3.isEmpty()).isTrue();
    }

    @Test
    public void testGetEntityLinkages_shortcutIdToAppId() {
        mDbHelper.writableTransaction(
                db -> {
                    mDbHelper.onCreate(db);
                    // Insert label name into database. If DB is queried, this label will be in the
                    // clusters.
                    Map<String, Map<String, Set<String>>> shortcuts =
                            Map.of(
                                    "com.google.pwm.test1",
                                    Map.of(SHORTCUT_ID1, Set.of(NAME1)),
                                    GMAIL_PKG_NAME,
                                    Map.of(SHORTCUT_ID2, Set.of(NAME2)));
                    EntityEdgeDbHelper.insertShortcuts(db, shortcuts);
                    return null;
                });

        // 1. Querying shortcut IDs only: should resolve in-memory directly
        EntityIdMapper mapper1 =
                mManager.getEntityLinkages(
                        Set.of(mShortcutEid1, mShortcutEid2), Set.of(EntityId.TYPE_USER_PACKAGE));

        assertThat(mapper1.getTargetIds(mShortcutEid1, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(mAppEid1);
        assertThat(mapper1.getTargetIds(mShortcutEid2, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(mAppEidGmail);
        // Verify database was NOT read (no name fields resolved)
        assertThat(mapper1.getTargetIds(mShortcutEid1, EntityId.TYPE_NAME)).isEmpty();

        // 2. Mixed lookup containing APP_EID and target is app ID only: should still resolve
        // in-memory directly and not load full clusters from DB.
        EntityIdMapper mapper2 =
                mManager.getEntityLinkages(
                        Set.of(mShortcutEid1, mAppEidGmail), Set.of(EntityId.TYPE_USER_PACKAGE));

        assertThat(mapper2.getTargetIds(mShortcutEid1, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(mAppEid1);
        assertThat(mapper2.getTargetIds(mShortcutEid1, EntityId.TYPE_NAME)).isEmpty();
        assertThat(mapper2.getTargetIds(mShortcutEid2, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(mAppEidGmail);
        assertThat(mapper2.getTargetIds(mShortcutEid2, EntityId.TYPE_NAME)).isEmpty();
    }

    @Test
    public void testGetEntityLinkages_appIdToShortcutId() {
        mDbHelper.writableTransaction(
                db -> {
                    mDbHelper.onCreate(db);
                    LongSparseArray<Set<EntityField>> contacts = new LongSparseArray<>();
                    contacts.put(CONTACT_ID1, Set.of(new EntityField(EntityId.TYPE_NAME, NAME1)));
                    EntityEdgeDbHelper.insertContacts(db, contacts);

                    Map<String, Map<String, Set<String>>> shortcuts =
                            Map.of("com.google.pwm.test1", Map.of(SHORTCUT_ID1, Set.of(NAME1)));
                    EntityEdgeDbHelper.insertShortcuts(db, shortcuts);
                    return null;
                });

        EntityIdMapper mapper1 =
                mManager.getEntityLinkages(Set.of(mAppEid1), Set.of(EntityId.TYPE_SHORTCUT_ID));

        assertThat(mapper1.getTargetIds(mContactEid1, EntityId.TYPE_NAME))
                .containsExactly(mNameEid1);
        assertThat(mapper1.getTargetIds(mShortcutEid1, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(mAppEid1);
        assertThat(mapper1.getTargetIds(mShortcutEid1, EntityId.TYPE_NAME))
                .containsExactly(mNameEid1);

        EntityIdMapper mapper2 =
                mManager.getEntityLinkages(
                        Set.of(mAppEid1, mShortcutEid1), Set.of(EntityId.TYPE_SHORTCUT_ID));
        assertThat(mapper2.getTargetIds(mShortcutEid1, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(mAppEid1);
    }
}
