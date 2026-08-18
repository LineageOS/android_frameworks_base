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

import static com.android.server.people.prediction.testutils.CollectionUtils.*;
import static com.google.common.truth.Truth.assertThat;

import android.app.ActivityThread;
import android.app.people.EntityId;
import android.content.Context;
import android.content.pm.ShortcutId;
import android.content.pm.UserPackage;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.LongSparseArray;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.people.prediction.linkage.EntityEdgeContract.CoupledEdge;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public final class EntityLinkageManagerTest {

    private static final long CONTACT_ID1 = 1L;
    private static final long CONTACT_ID2 = 2L;
    private static final long CONTACT_ID3 = 3L;

    private static final String NAME1 = "name1";
    private static final String NAME2 = "name2";
    private static final String NAME3 = "name3";
    private static final String EMAIL1 = "u1@gmail.com";
    private static final String EMAIL2 = "u2@gmail.com";
    private static final String PHONE1 = "+11111111111";
    private static final String PHONE2 = "+22222222222";

    private static final String PKG_NAME = "com.google.pwm.test1";
    private static final String GMAIL_PKG_NAME = "com.google.android.gm";
    private static final String SHORTCUT_ID1 = "shortcut-id1";
    private static final String SHORTCUT_ID2 = "shortcut-id2";
    private static final String SHORTCUT_ID3 = "shortcut-id3";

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

        mAppId1 = UserPackage.of(userId, PKG_NAME);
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
                    LongSparseArray<ArraySet<EntityField>> contacts = new LongSparseArray<>();
                    contacts.put(
                            CONTACT_ID1,
                            arraySetOf(
                                    new EntityField(EntityId.TYPE_NAME, NAME1),
                                    new EntityField(EntityId.TYPE_PHONE_NUMBER, PHONE1)));
                    contacts.put(
                            CONTACT_ID2, arraySetOf(new EntityField(EntityId.TYPE_NAME, NAME2)));
                    EntityEdgeDbHelper.insertContacts(db, contacts);

                    // Populates Shortcuts
                    ArrayMap<String, ArrayMap<String, ArraySet<String>>> shortcuts =
                            arrayMapOf(
                                    PKG_NAME, arrayMapOf(SHORTCUT_ID1, arraySetOf(NAME3, PHONE1)));
                    EntityEdgeDbHelper.insertShortcuts(db, shortcuts);
                    return null;
                });

        // Test querying CONTACT_EID1, SHORTCUT_EID1, or PHONE_EID1: they should resolve same merged
        // map
        EntityId[] queryIds = {mContactEid1, mShortcutEid1, mPhoneEid1};
        for (EntityId queryId : queryIds) {
            EntityIdMapper mapper = mManager.getEntityLinkages(arraySetOf(queryId), arraySetOf());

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
            EntityIdMapper mapper = mManager.getEntityLinkages(arraySetOf(queryId), arraySetOf());
            assertThat(mapper.getTargetIds(mContactEid2, EntityId.TYPE_NAME))
                    .containsExactly(mNameEid2);
            assertThat(mapper.getTargetIds(mNameEid2, EntityId.TYPE_CONTACT_ID))
                    .containsExactly(mContactEid2);
            assertThat(mapper.getTargetIds(mContactEid1, EntityId.TYPE_NAME)).isEmpty();
        }
    }

    @Test
    public void testGetEntityLinkages_emptyLookupKeySet() {
        EntityIdMapper mapper = mManager.getEntityLinkages(arraySetOf(), arraySetOf());
        assertThat(mapper.isEmpty()).isTrue();
    }

    @Test
    public void testGetEntityLinkages_singleEntityTypeNeeded() {
        mDbHelper.writableTransaction(
                db -> {
                    mDbHelper.onCreate(db);
                    // Populates Contacts
                    LongSparseArray<ArraySet<EntityField>> contacts = new LongSparseArray<>();
                    contacts.put(
                            CONTACT_ID1,
                            arraySetOf(
                                    new EntityField(EntityId.TYPE_NAME, NAME1),
                                    new EntityField(EntityId.TYPE_PHONE_NUMBER, PHONE1)));
                    contacts.put(
                            CONTACT_ID2, arraySetOf(new EntityField(EntityId.TYPE_NAME, NAME2)));
                    EntityEdgeDbHelper.insertContacts(db, contacts);

                    // Populates Shortcuts
                    ArrayMap<String, ArrayMap<String, ArraySet<String>>> shortcuts =
                            arrayMapOf(
                                    "com.google.pwm.test1",
                                    arrayMapOf(SHORTCUT_ID1, arraySetOf(NAME3, PHONE1)));
                    EntityEdgeDbHelper.insertShortcuts(db, shortcuts);
                    return null;
                });

        EntityIdMapper mapper1 =
                mManager.getEntityLinkages(
                        arraySetOf(mContactEid1, mContactEid2),
                        arraySetOf(EntityId.TYPE_CONTACT_ID));
        assertThat(mapper1.isEmpty()).isTrue();

        EntityIdMapper mapper2 =
                mManager.getEntityLinkages(
                        arraySetOf(mShortcutEid1, mShortcutEid2),
                        arraySetOf(EntityId.TYPE_SHORTCUT_ID));
        assertThat(mapper2.isEmpty()).isTrue();

        EntityIdMapper mapper3 =
                mManager.getEntityLinkages(
                        arraySetOf(mAppEid1, mAppEidGmail), arraySetOf(EntityId.TYPE_USER_PACKAGE));
        assertThat(mapper3.isEmpty()).isTrue();
    }

    @Test
    public void testGetEntityLinkages_shortcutIdToAppId() {
        mDbHelper.writableTransaction(
                db -> {
                    mDbHelper.onCreate(db);
                    // Insert label name into database. If DB is queried, this label will be in the
                    // clusters.
                    ArrayMap<String, ArrayMap<String, ArraySet<String>>> shortcuts =
                            arrayMapOf(
                                    "com.google.pwm.test1",
                                    arrayMapOf(SHORTCUT_ID1, arraySetOf(NAME1)),
                                    GMAIL_PKG_NAME,
                                    arrayMapOf(SHORTCUT_ID2, arraySetOf(NAME2)));
                    EntityEdgeDbHelper.insertShortcuts(db, shortcuts);
                    return null;
                });

        // 1. Querying shortcut IDs only: should resolve in-memory directly
        EntityIdMapper mapper1 =
                mManager.getEntityLinkages(
                        arraySetOf(mShortcutEid1, mShortcutEid2),
                        arraySetOf(EntityId.TYPE_USER_PACKAGE));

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
                        arraySetOf(mShortcutEid1, mAppEidGmail),
                        arraySetOf(EntityId.TYPE_USER_PACKAGE));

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
                    LongSparseArray<ArraySet<EntityField>> contacts = new LongSparseArray<>();
                    contacts.put(
                            CONTACT_ID1, arraySetOf(new EntityField(EntityId.TYPE_NAME, NAME1)));
                    EntityEdgeDbHelper.insertContacts(db, contacts);

                    ArrayMap<String, ArrayMap<String, ArraySet<String>>> shortcuts =
                            arrayMapOf(
                                    "com.google.pwm.test1",
                                    arrayMapOf(SHORTCUT_ID1, arraySetOf(NAME1)));
                    EntityEdgeDbHelper.insertShortcuts(db, shortcuts);
                    return null;
                });

        EntityIdMapper mapper1 =
                mManager.getEntityLinkages(
                        arraySetOf(mAppEid1), arraySetOf(EntityId.TYPE_SHORTCUT_ID));

        assertThat(mapper1.getTargetIds(mContactEid1, EntityId.TYPE_NAME))
                .containsExactly(mNameEid1);
        assertThat(mapper1.getTargetIds(mShortcutEid1, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(mAppEid1);
        assertThat(mapper1.getTargetIds(mShortcutEid1, EntityId.TYPE_NAME))
                .containsExactly(mNameEid1);

        EntityIdMapper mapper2 =
                mManager.getEntityLinkages(
                        arraySetOf(mAppEid1, mShortcutEid1), arraySetOf(EntityId.TYPE_SHORTCUT_ID));
        assertThat(mapper2.getTargetIds(mShortcutEid1, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(mAppEid1);
    }

    @Test
    public void testGetEntityLinkages_byAppId() {
        // Populate contacts: Contact 1 -> Name 1, Phone 1
        LongSparseArray<ArraySet<EntityId>> contacts = new LongSparseArray<>();
        contacts.put(CONTACT_ID1, arraySetOf(mNameEid1, mPhoneEid1));

        // Populate shortcuts:
        // Shortcut 1 (App 1) -> Name 1
        // Shortcut 2 (App 2 / Gmail) -> Name 2, Phone 1
        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts =
                arrayMapOf(
                        PKG_NAME, arrayMapOf(SHORTCUT_ID1, arraySetOf(mNameEid1)),
                        GMAIL_PKG_NAME,
                                arrayMapOf(SHORTCUT_ID2, arraySetOf(mNameEid2, mPhoneEid1)));

        mManager.populateContacts(contacts);
        mManager.populateShortcuts(shortcuts);

        // Query by App 1 Eid (mAppEid1)
        EntityIdMapper mapper = mManager.getEntityLinkages(arraySetOf(mAppEid1), arraySetOf());

        // Verify Contact 1 is resolved on Name 1 (coupled via Shortcut 1).
        assertThat(mapper.getTargetIds(mContactEid1, EntityId.TYPE_NAME))
                .containsExactly(mNameEid1);

        // Phone 1 of Contact 1 is not resolved because the first-hop query for App ID
        // uses SHORTCUT_TO_APP_TABLE, which does not return the shortcut's fields (field_id is
        // null).
        // This prevents the 2-hop BFS from expanding Contact 1 to retrieve its other fields.
        assertThat(mapper.getTargetIds(mContactEid1, EntityId.TYPE_PHONE_NUMBER)).isEmpty();

        // Verify Shortcut 1 is resolved
        assertThat(mapper.getTargetIds(mShortcutEid1, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(mAppEid1);
        assertThat(mapper.getTargetIds(mShortcutEid1, EntityId.TYPE_NAME))
                .containsExactly(mNameEid1);

        // Shortcut 2 (Gmail) package is resolved in-memory, but its fields are not resolved
        // because we cannot traverse past Contact 1 to find the Phone 1 coupling.
        assertThat(mapper.getTargetIds(mShortcutEid2, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(mAppEidGmail);
        assertThat(mapper.getTargetIds(mShortcutEid2, EntityId.TYPE_NAME)).isEmpty();
        assertThat(mapper.getTargetIds(mShortcutEid2, EntityId.TYPE_PHONE_NUMBER)).isEmpty();
    }

    @Test
    public void testPopulateEntityLinkage() {
        // 1. Prepare clean mappings
        LongSparseArray<ArraySet<EntityId>> contacts = new LongSparseArray<>();
        contacts.put(CONTACT_ID1, arraySetOf(mNameEid1, mPhoneEid1));
        contacts.put(CONTACT_ID2, arraySetOf(mNameEid2));

        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts =
                arrayMapOf(PKG_NAME, arrayMapOf(SHORTCUT_ID1, arraySetOf(mNameEid3, mPhoneEid1)));

        // 2. Call populate
        mManager.populateContacts(contacts);
        mManager.populateShortcuts(shortcuts);

        // 3. Query and verify using the same assertions as testGetEntityLinkages
        EntityId[] queryIds = {mContactEid1, mShortcutEid1, mPhoneEid1};
        for (EntityId queryId : queryIds) {
            EntityIdMapper mapper = mManager.getEntityLinkages(arraySetOf(queryId), arraySetOf());

            assertThat(mapper.getTargetIds(mContactEid1, EntityId.TYPE_NAME))
                    .containsExactly(mNameEid1);
            assertThat(mapper.getTargetIds(mContactEid1, EntityId.TYPE_PHONE_NUMBER))
                    .containsExactly(mPhoneEid1);

            assertThat(mapper.getTargetIds(mShortcutEid1, EntityId.TYPE_USER_PACKAGE))
                    .containsExactly(mAppEid1);
            assertThat(mapper.getTargetIds(mShortcutEid1, EntityId.TYPE_NAME))
                    .containsExactly(mNameEid3, mNameEid1);
            assertThat(mapper.getTargetIds(mShortcutEid1, EntityId.TYPE_PHONE_NUMBER))
                    .containsExactly(mPhoneEid1);
        }
    }

    @Test
    public void testUpdateEntityLinkage() {
        // 1. Initial populate
        LongSparseArray<ArraySet<EntityId>> contacts1 = new LongSparseArray<>();
        contacts1.put(CONTACT_ID1, arraySetOf(mNameEid1));
        contacts1.put(CONTACT_ID2, arraySetOf(mNameEid2));

        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts1 =
                arrayMapOf(PKG_NAME, arrayMapOf(SHORTCUT_ID1, arraySetOf(mNameEid3)));

        mManager.populateContacts(contacts1);
        mManager.populateShortcuts(shortcuts1);

        // 2. Prepare update (Contact 1 adds phone, Contact 2 deleted, Shortcut 1 adds phone)
        LongSparseArray<ArraySet<EntityId>> contacts2 = new LongSparseArray<>();
        contacts2.put(CONTACT_ID1, arraySetOf(mNameEid1, mPhoneEid1));

        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts2 =
                arrayMapOf(PKG_NAME, arrayMapOf(SHORTCUT_ID1, arraySetOf(mNameEid3, mPhoneEid1)));

        // 3. Call update (Contact 2 deleted, no shortcut deletes)
        contacts2.put(CONTACT_ID2, null);
        mManager.updateContacts(contacts2);
        mManager.updateShortcuts(shortcuts2);

        // 4. Query and verify
        EntityIdMapper mapper = mManager.getEntityLinkages(arraySetOf(mContactEid1), arraySetOf());

        // Contact 1 should have name1 and phone1
        assertThat(mapper.getTargetIds(mContactEid1, EntityId.TYPE_NAME))
                .containsExactly(mNameEid1);
        assertThat(mapper.getTargetIds(mContactEid1, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(mPhoneEid1);

        // Shortcut 1 should have name3 and phone1, and link to App1 and Contact 1
        assertThat(mapper.getTargetIds(mShortcutEid1, EntityId.TYPE_USER_PACKAGE))
                .containsExactly(mAppEid1);
        assertThat(mapper.getTargetIds(mShortcutEid1, EntityId.TYPE_NAME))
                .containsExactly(mNameEid3, mNameEid1);

        // Contact 2 should be deleted (querying it returns empty)
        EntityIdMapper mapper2 = mManager.getEntityLinkages(arraySetOf(mContactEid2), arraySetOf());
        assertThat(mapper2.isEmpty()).isTrue();
    }

    @Test
    public void testUpdateEntityLinkage_detailed() {
        // 1. Initial add: Contact 1 with Name 1, Email 1, Phone 1
        LongSparseArray<ArraySet<EntityId>> contacts1 = new LongSparseArray<>();
        contacts1.put(CONTACT_ID1, arraySetOf(mNameEid1, mEmailEid1, mPhoneEid1));

        mManager.updateContacts(contacts1);

        EntityIdMapper mapper1 = mManager.getEntityLinkages(arraySetOf(mContactEid1), arraySetOf());
        assertThat(mapper1.getTargetIds(mContactEid1, EntityId.TYPE_NAME))
                .containsExactly(mNameEid1);
        assertThat(mapper1.getTargetIds(mContactEid1, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(mEmailEid1);
        assertThat(mapper1.getTargetIds(mContactEid1, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(mPhoneEid1);

        // 2. Update: Swap Email 1 for Phone 2 (so now it has Name 1, Phone 1, Phone 2, and NO Email
        // 1)
        EntityId phoneEid2 = EntityId.phoneNumber(PHONE2);
        LongSparseArray<ArraySet<EntityId>> contacts2 = new LongSparseArray<>();
        contacts2.put(CONTACT_ID1, arraySetOf(mNameEid1, mPhoneEid1, phoneEid2));

        mManager.updateContacts(contacts2);

        EntityIdMapper mapper2 = mManager.getEntityLinkages(arraySetOf(mContactEid1), arraySetOf());
        assertThat(mapper2.getTargetIds(mContactEid1, EntityId.TYPE_NAME))
                .containsExactly(mNameEid1);
        assertThat(mapper2.getTargetIds(mContactEid1, EntityId.TYPE_EMAIL_ADDRESS))
                .isEmpty(); // Gone!
        assertThat(mapper2.getTargetIds(mContactEid1, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(mPhoneEid1, phoneEid2);

        // 3. Delete: Delete Contact 1
        LongSparseArray<ArraySet<EntityId>> deletes = new LongSparseArray<>();
        deletes.put(CONTACT_ID1, null);
        mManager.updateContacts(deletes);

        EntityIdMapper mapper3 = mManager.getEntityLinkages(arraySetOf(mContactEid1), arraySetOf());
        assertThat(mapper3.isEmpty()).isTrue();
    }

    @Test
    public void testPopulateContacts() {
        EntityId emailEid2 = EntityId.emailAddress(EMAIL2);
        // 1. Prepare clean mappings
        LongSparseArray<ArraySet<EntityId>> contacts = new LongSparseArray<>();
        contacts.put(CONTACT_ID1, arraySetOf(mNameEid1, mEmailEid1, mPhoneEid1));
        contacts.put(CONTACT_ID2, arraySetOf(mNameEid2, emailEid2));
        contacts.put(CONTACT_ID3, arraySetOf(mPhoneEid1));

        // Expected edges in DB
        ArraySet<CoupledEdge> expectedEdges =
                arraySetOf(
                        new CoupledEdge(CONTACT_ID1, EntityId.TYPE_NAME, NAME1, null, null),
                        new CoupledEdge(
                                CONTACT_ID1, EntityId.TYPE_EMAIL_ADDRESS, EMAIL1, null, null),
                        new CoupledEdge(
                                CONTACT_ID1, EntityId.TYPE_PHONE_NUMBER, PHONE1, null, null),
                        new CoupledEdge(CONTACT_ID2, EntityId.TYPE_NAME, NAME2, null, null),
                        new CoupledEdge(
                                CONTACT_ID2, EntityId.TYPE_EMAIL_ADDRESS, EMAIL2, null, null),
                        new CoupledEdge(
                                CONTACT_ID3, EntityId.TYPE_PHONE_NUMBER, PHONE1, null, null));

        // 2. Call populate
        mManager.populateContacts(contacts);

        // 3. Verify DB state directly
        mDbHelper.readOnlyTransaction(
                db -> {
                    ArraySet<CoupledEdge> actualEdges =
                            EntityEdgeDbHelper.getContactCentricEdges(
                                    db,
                                    arraySetOf(CONTACT_ID1, CONTACT_ID2, CONTACT_ID3),
                                    arraySetOf());
                    assertThat(actualEdges).containsExactlyElementsIn(expectedEdges);
                    return null;
                });
    }

    @Test
    public void testPopulateShortcuts() {
        EntityId phoneEid2 = EntityId.phoneNumber(PHONE2);
        EntityId emailEid2 = EntityId.emailAddress(EMAIL2);

        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts =
                arrayMapOf(
                        PKG_NAME,
                                arrayMapOf(
                                        SHORTCUT_ID1,
                                        arraySetOf(mNameEid3, mPhoneEid1),
                                        SHORTCUT_ID3,
                                        arraySetOf(phoneEid2)),
                        GMAIL_PKG_NAME, arrayMapOf(SHORTCUT_ID2, arraySetOf(emailEid2)));

        // Expected edges in DB
        ArraySet<CoupledEdge> expectedEdges =
                arraySetOf(
                        new CoupledEdge(null, EntityId.TYPE_NAME, NAME3, SHORTCUT_ID1, PKG_NAME),
                        new CoupledEdge(
                                null, EntityId.TYPE_PHONE_NUMBER, PHONE1, SHORTCUT_ID1, PKG_NAME),
                        new CoupledEdge(
                                null,
                                EntityId.TYPE_EMAIL_ADDRESS,
                                EMAIL2,
                                SHORTCUT_ID2,
                                GMAIL_PKG_NAME),
                        new CoupledEdge(
                                null, EntityId.TYPE_PHONE_NUMBER, PHONE2, SHORTCUT_ID3, PKG_NAME));

        // 2. Call populate
        mManager.populateShortcuts(shortcuts);

        // 3. Verify DB state directly
        mDbHelper.readOnlyTransaction(
                db -> {
                    ArraySet<CoupledEdge> actualEdges =
                            EntityEdgeDbHelper.getShortcutCentricEdges(
                                    db,
                                    arrayMapOf(
                                            PKG_NAME, arraySetOf(SHORTCUT_ID1, SHORTCUT_ID3),
                                            GMAIL_PKG_NAME, arraySetOf(SHORTCUT_ID2)),
                                    arraySetOf());
                    assertThat(actualEdges).containsExactlyElementsIn(expectedEdges);
                    return null;
                });
    }

    @Test
    public void testJoinedContactAndShortcut() {
        // Step 1: Populate Contact 1 (Name 1, Phone 1) and Shortcut 1 (Name 2, Phone 1)
        // They should couple on Phone 1.
        LongSparseArray<ArraySet<EntityId>> contacts = new LongSparseArray<>();
        contacts.put(CONTACT_ID1, arraySetOf(mNameEid1, mPhoneEid1));

        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts =
                arrayMapOf(PKG_NAME, arrayMapOf(SHORTCUT_ID1, arraySetOf(mNameEid2, mPhoneEid1)));

        mManager.populateContacts(contacts);
        mManager.populateShortcuts(shortcuts);

        mDbHelper.readOnlyTransaction(
                db -> {
                    ArraySet<CoupledEdge> contactEdges =
                            EntityEdgeDbHelper.getContactCentricEdges(
                                    db, arraySetOf(CONTACT_ID1), arraySetOf());
                    assertThat(contactEdges)
                            .containsExactly(
                                    new CoupledEdge(
                                            CONTACT_ID1, EntityId.TYPE_NAME, NAME1, null, null),
                                    new CoupledEdge(
                                            CONTACT_ID1,
                                            EntityId.TYPE_PHONE_NUMBER,
                                            PHONE1,
                                            SHORTCUT_ID1,
                                            PKG_NAME));

                    ArraySet<CoupledEdge> shortcutEdges =
                            EntityEdgeDbHelper.getShortcutCentricEdges(
                                    db,
                                    arrayMapOf(PKG_NAME, arraySetOf(SHORTCUT_ID1)),
                                    arraySetOf());
                    assertThat(shortcutEdges)
                            .containsExactly(
                                    new CoupledEdge(
                                            null,
                                            EntityId.TYPE_NAME,
                                            NAME2,
                                            SHORTCUT_ID1,
                                            PKG_NAME),
                                    new CoupledEdge(
                                            CONTACT_ID1,
                                            EntityId.TYPE_PHONE_NUMBER,
                                            PHONE1,
                                            SHORTCUT_ID1,
                                            PKG_NAME));
                    return null;
                });

        // Step 2: Update the shortcut to only have Name 1 (removing Phone 1 and Name 2).
        // This should couple them on Name 1, and decouple Phone 1.
        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts2 =
                arrayMapOf(PKG_NAME, arrayMapOf(SHORTCUT_ID1, arraySetOf(mNameEid1)));

        mManager.updateShortcuts(shortcuts2);

        mDbHelper.readOnlyTransaction(
                db -> {
                    ArraySet<CoupledEdge> contactEdges =
                            EntityEdgeDbHelper.getContactCentricEdges(
                                    db, arraySetOf(CONTACT_ID1), arraySetOf());
                    assertThat(contactEdges)
                            .containsExactly(
                                    new CoupledEdge(
                                            CONTACT_ID1,
                                            EntityId.TYPE_NAME,
                                            NAME1,
                                            SHORTCUT_ID1,
                                            PKG_NAME),
                                    new CoupledEdge(
                                            CONTACT_ID1,
                                            EntityId.TYPE_PHONE_NUMBER,
                                            PHONE1,
                                            null,
                                            null));

                    ArraySet<CoupledEdge> shortcutEdges =
                            EntityEdgeDbHelper.getShortcutCentricEdges(
                                    db,
                                    arrayMapOf(PKG_NAME, arraySetOf(SHORTCUT_ID1)),
                                    arraySetOf());
                    assertThat(shortcutEdges)
                            .containsExactly(
                                    new CoupledEdge(
                                            CONTACT_ID1,
                                            EntityId.TYPE_NAME,
                                            NAME1,
                                            SHORTCUT_ID1,
                                            PKG_NAME));
                    return null;
                });

        // Step 3: Delete the contact.
        // Shortcut 1 should remain in the DB but decouple from Contact 1.
        LongSparseArray<ArraySet<EntityId>> deletes = new LongSparseArray<>();
        deletes.put(CONTACT_ID1, null);
        mManager.updateContacts(deletes);

        mDbHelper.readOnlyTransaction(
                db -> {
                    ArraySet<CoupledEdge> contactEdges =
                            EntityEdgeDbHelper.getContactCentricEdges(
                                    db, arraySetOf(CONTACT_ID1), arraySetOf());
                    assertThat(contactEdges).isEmpty();

                    ArraySet<CoupledEdge> shortcutEdges =
                            EntityEdgeDbHelper.getShortcutCentricEdges(
                                    db,
                                    arrayMapOf(PKG_NAME, arraySetOf(SHORTCUT_ID1)),
                                    arraySetOf());
                    assertThat(shortcutEdges)
                            .containsExactly(
                                    new CoupledEdge(
                                            null,
                                            EntityId.TYPE_NAME,
                                            NAME1,
                                            SHORTCUT_ID1,
                                            PKG_NAME));
                    return null;
                });
    }

    @Test
    public void testUpdateShortcuts_clearsRemovedShortcutsInPackage() {
        // Step 1: Populate package with Shortcut 1 and Shortcut 2
        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts1 =
                arrayMapOf(
                        PKG_NAME,
                        arrayMapOf(
                                SHORTCUT_ID1, arraySetOf(mNameEid1),
                                SHORTCUT_ID2, arraySetOf(mNameEid2)));
        mManager.updateShortcuts(shortcuts1);

        // Step 2: Update package snapshot with only Shortcut 1 (Shortcut 2 is removed)
        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts2 =
                arrayMapOf(PKG_NAME, arrayMapOf(SHORTCUT_ID1, arraySetOf(mNameEid1)));
        mManager.updateShortcuts(shortcuts2);

        // Verify Shortcut 2 is removed from DB
        mDbHelper.readOnlyTransaction(
                db -> {
                    ArraySet<CoupledEdge> shortcut2Edges =
                            EntityEdgeDbHelper.getShortcutCentricEdges(
                                    db,
                                    arrayMapOf(PKG_NAME, arraySetOf(SHORTCUT_ID2)),
                                    arraySetOf());
                    assertThat(shortcut2Edges).isEmpty();
                    return null;
                });
    }

    @Test
    public void testUpdateShortcuts_emptyPackageClearsShortcuts() {
        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> shortcuts =
                arrayMapOf(PKG_NAME, arrayMapOf(SHORTCUT_ID1, arraySetOf(mNameEid1)));
        mManager.updateShortcuts(shortcuts);

        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> emptyUpdate = new ArrayMap<>(1);
        emptyUpdate.put(PKG_NAME, new ArrayMap<>(0));
        mManager.updateShortcuts(emptyUpdate);

        mDbHelper.readOnlyTransaction(
                db -> {
                    ArraySet<CoupledEdge> edges =
                            EntityEdgeDbHelper.getShortcutCentricEdges(
                                    db,
                                    arrayMapOf(PKG_NAME, arraySetOf(SHORTCUT_ID1)),
                                    arraySetOf());
                    assertThat(edges).isEmpty();
                    return null;
                });
    }

    @Test
    public void testUpdateContacts() {
        // Step 1: Add Contact 1 (Name 1, Email 1, Phone 1)
        LongSparseArray<ArraySet<EntityId>> contacts1 = new LongSparseArray<>();
        contacts1.put(CONTACT_ID1, arraySetOf(mNameEid1, mEmailEid1, mPhoneEid1));

        mManager.updateContacts(contacts1);

        mDbHelper.readOnlyTransaction(
                db -> {
                    ArraySet<CoupledEdge> edges =
                            EntityEdgeDbHelper.getContactCentricEdges(
                                    db, arraySetOf(CONTACT_ID1), arraySetOf());
                    assertThat(edges)
                            .containsExactly(
                                    new CoupledEdge(
                                            CONTACT_ID1, EntityId.TYPE_NAME, NAME1, null, null),
                                    new CoupledEdge(
                                            CONTACT_ID1,
                                            EntityId.TYPE_EMAIL_ADDRESS,
                                            EMAIL1,
                                            null,
                                            null),
                                    new CoupledEdge(
                                            CONTACT_ID1,
                                            EntityId.TYPE_PHONE_NUMBER,
                                            PHONE1,
                                            null,
                                            null));
                    return null;
                });

        // Step 2: Update Contact 1 (Name 1, Phone 1, Phone 2) -> Email 1 is deleted, Phone 2 added
        EntityId phoneEid2 = EntityId.phoneNumber(PHONE2);
        LongSparseArray<ArraySet<EntityId>> contacts2 = new LongSparseArray<>();
        contacts2.put(CONTACT_ID1, arraySetOf(mNameEid1, mPhoneEid1, phoneEid2));

        mManager.updateContacts(contacts2);

        mDbHelper.readOnlyTransaction(
                db -> {
                    ArraySet<CoupledEdge> edges =
                            EntityEdgeDbHelper.getContactCentricEdges(
                                    db, arraySetOf(CONTACT_ID1), arraySetOf());
                    assertThat(edges)
                            .containsExactly(
                                    new CoupledEdge(
                                            CONTACT_ID1, EntityId.TYPE_NAME, NAME1, null, null),
                                    new CoupledEdge(
                                            CONTACT_ID1,
                                            EntityId.TYPE_PHONE_NUMBER,
                                            PHONE1,
                                            null,
                                            null),
                                    new CoupledEdge(
                                            CONTACT_ID1,
                                            EntityId.TYPE_PHONE_NUMBER,
                                            PHONE2,
                                            null,
                                            null));
                    return null;
                });

        // Step 3: No-op update (empty list)
        mManager.updateContacts(new LongSparseArray<>());

        mDbHelper.readOnlyTransaction(
                db -> {
                    ArraySet<CoupledEdge> edges =
                            EntityEdgeDbHelper.getContactCentricEdges(
                                    db, arraySetOf(CONTACT_ID1), arraySetOf());
                    assertThat(edges)
                            .containsExactly(
                                    new CoupledEdge(
                                            CONTACT_ID1, EntityId.TYPE_NAME, NAME1, null, null),
                                    new CoupledEdge(
                                            CONTACT_ID1,
                                            EntityId.TYPE_PHONE_NUMBER,
                                            PHONE1,
                                            null,
                                            null),
                                    new CoupledEdge(
                                            CONTACT_ID1,
                                            EntityId.TYPE_PHONE_NUMBER,
                                            PHONE2,
                                            null,
                                            null));
                    return null;
                });

        // Step 4: Delete Contact 1
        LongSparseArray<ArraySet<EntityId>> deletes = new LongSparseArray<>();
        deletes.put(CONTACT_ID1, null);
        mManager.updateContacts(deletes);

        mDbHelper.readOnlyTransaction(
                db -> {
                    ArraySet<CoupledEdge> edges =
                            EntityEdgeDbHelper.getContactCentricEdges(
                                    db, arraySetOf(CONTACT_ID1), arraySetOf());
                    assertThat(edges).isEmpty();
                    return null;
                });
    }
}
