/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.people.prediction.linkage;

import static com.android.server.people.prediction.linkage.TestDatabase.CEDGE_CONTACT_ID_IDX;
import static com.android.server.people.prediction.linkage.TestDatabase.CEDGE_FIELD_ID_IDX;
import static com.android.server.people.prediction.linkage.TestDatabase.SEDGE_SHORTCUT_ID_IDX;
import static com.android.server.people.prediction.linkage.TestDatabase.SEDGE_FIELD_ID_IDX;
import static com.android.server.people.prediction.utils.CursorUtils.getIntOrNull;
import static com.android.server.people.prediction.utils.CursorUtils.getLongOrNull;
import static com.android.server.people.prediction.utils.CursorUtils.getStringOrNull;
import static com.google.common.truth.Truth.assertThat;

import android.app.ActivityThread;
import android.app.people.EntityId;
import android.app.people.flags.Flags;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.os.UserHandle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.LongSparseArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.people.prediction.linkage.EntityEdgeContract.AppPackage;
import com.android.server.people.prediction.linkage.EntityEdgeContract.ContactEdge;
import com.android.server.people.prediction.linkage.EntityEdgeContract.CoupledEdge;
import com.android.server.people.prediction.linkage.EntityEdgeContract.ShortcutEdge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_PWM_SERVICE)
@RunWith(AndroidJUnit4.class)
public final class EntityEdgeDbHelperTest {

    private static final String DB_PATH_TMPL = "/data/system_ce/%d/pwm_entity_edge.db";
    private static final long CONTACT_ID1 = 1001;
    private static final long CONTACT_ID2 = 1002;
    private static final long CONTACT_ID3 = 1003;
    private static final String NAME1 = "John Doe";
    private static final String NAME2 = "Jane Doe";
    private static final String EMAIL1 = "john@example.com";
    private static final String EMAIL2 = "jane@example.com";
    private static final String PHONE1 = "123456789";
    private static final String PHONE2 = "987654321";
    private static final String APP_PKG_NAME1 = "com.test.app1";
    private static final String APP_PKG_NAME2 = "com.test.app2";
    private static final String SHORTCUT_ID1 = "sc_1";
    private static final String SHORTCUT_ID2 = "sc_2";
    private static final String SHORTCUT_ID3 = "sc_3";
    private static final String SHORTCUT_ID4 = "sc_4";

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private Context mSystemContext;
    private TestDatabase mDb;
    private EntityEdgeDbHelper mDbHelper;

    @Before
    public void setUp() {
        mSystemContext = ActivityThread.currentSystemContext();
        mDb = new TestDatabase();
        mDbHelper = new EntityEdgeDbHelper(mSystemContext);
    }

    @After
    public void tearDown() {
        mDb.close();
    }

    private static CoupledEdge contactEdge(long contactId, int fieldType, String fieldId) {
        return new CoupledEdge(
                contactId, fieldType, fieldId, /* shortcutId= */ null, /* appPackageName= */ null);
    }

    private static CoupledEdge shortcutEdge(long appPkgId, String shortcutId, String fieldId) {
        return new CoupledEdge(
                /* contactId= */ null,
                /* fieldType= */ null,
                fieldId,
                shortcutId,
                String.valueOf(appPkgId));
    }

    @Test
    public void testGetDatabasePath_primaryUser() throws Exception {
        assertThat(mDbHelper.getDatabaseName())
                .isEqualTo(String.format(DB_PATH_TMPL, UserHandle.USER_SYSTEM));
    }

    @Test
    public void testGetDatabasePath_secondaryUser() throws Exception {
        int userId = 10;
        Context context = mSystemContext.createContextAsUser(UserHandle.of(userId), /* flags= */ 0);

        EntityEdgeDbHelper helper = new EntityEdgeDbHelper(context);
        assertThat(helper.getDatabaseName()).isEqualTo(String.format(DB_PATH_TMPL, userId));
    }

    @Test
    public void testOnCreate() {
        mDbHelper.onCreate(mDb.get());

        // Verify tables exist
        assertThat(mDb.hasTable(AppPackage.TABLE_NAME)).isTrue();
        assertThat(mDb.hasTable(ContactEdge.TABLE_NAME)).isTrue();
        assertThat(mDb.hasTable(ShortcutEdge.TABLE_NAME)).isTrue();

        // Verify indices exist
        assertThat(mDb.hasIndex(ContactEdge.TABLE_NAME, CEDGE_CONTACT_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(ContactEdge.TABLE_NAME, CEDGE_FIELD_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(ShortcutEdge.TABLE_NAME, SEDGE_SHORTCUT_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(ShortcutEdge.TABLE_NAME, SEDGE_FIELD_ID_IDX)).isTrue();
    }

    @Test
    public void testOnUpgrade() {
        mDbHelper.onCreate(mDb.get());

        // Insert some test data into the tables
        ContentValues appPackageValues = new ContentValues();
        appPackageValues.put(AppPackage.NAME, APP_PKG_NAME1);
        long appPackageId = mDb.get().insert(AppPackage.TABLE_NAME, null, appPackageValues);
        assertThat(appPackageId).isGreaterThan(-1);

        ContentValues contactEdgeValues = new ContentValues();
        contactEdgeValues.put(ContactEdge.CONTACT_ID, CONTACT_ID1);
        contactEdgeValues.put(ContactEdge.FIELD_TYPE, EntityId.TYPE_PHONE_NUMBER);
        contactEdgeValues.put(ContactEdge.FIELD_ID, PHONE1);
        long contactEdgeId = mDb.get().insert(ContactEdge.TABLE_NAME, null, contactEdgeValues);
        assertThat(contactEdgeId).isGreaterThan(-1);

        ContentValues shortcutEdgeValues = new ContentValues();
        shortcutEdgeValues.put(ShortcutEdge.APP_PACKAGE_ID, (int) appPackageId);
        shortcutEdgeValues.put(ShortcutEdge.SHORTCUT_ID, SHORTCUT_ID1);
        shortcutEdgeValues.put(ShortcutEdge.FIELD_ID, EMAIL1);
        long shortcutEdgeId = mDb.get().insert(ShortcutEdge.TABLE_NAME, null, shortcutEdgeValues);
        assertThat(shortcutEdgeId).isGreaterThan(-1);

        assertThat(mDb.queryAll(AppPackage.TABLE_NAME).getCount()).isEqualTo(1);
        assertThat(mDb.queryAll(ContactEdge.TABLE_NAME).getCount()).isEqualTo(1);
        assertThat(mDb.queryAll(ShortcutEdge.TABLE_NAME).getCount()).isEqualTo(1);

        // Upgrade the database
        mDbHelper.onUpgrade(mDb.get(), 1, 2);

        // Verify tables and indices still exist
        assertThat(mDb.hasTable(AppPackage.TABLE_NAME)).isTrue();
        assertThat(mDb.hasTable(ContactEdge.TABLE_NAME)).isTrue();
        assertThat(mDb.hasTable(ShortcutEdge.TABLE_NAME)).isTrue();
        assertThat(mDb.hasIndex(ContactEdge.TABLE_NAME, CEDGE_CONTACT_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(ContactEdge.TABLE_NAME, CEDGE_FIELD_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(ShortcutEdge.TABLE_NAME, SEDGE_SHORTCUT_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(ShortcutEdge.TABLE_NAME, SEDGE_FIELD_ID_IDX)).isTrue();

        // Verify all tables are empty after upgrade (dropped and recreated)
        assertThat(mDb.queryAll(AppPackage.TABLE_NAME).getCount()).isEqualTo(0);
        assertThat(mDb.queryAll(ContactEdge.TABLE_NAME).getCount()).isEqualTo(0);
        assertThat(mDb.queryAll(ShortcutEdge.TABLE_NAME).getCount()).isEqualTo(0);
    }

    @Test
    public void testInsertContacts() {
        LongSparseArray<Set<EntityField>> contacts = new LongSparseArray<>();
        contacts.put(
                CONTACT_ID1,
                Set.of(
                        new EntityField(EntityId.TYPE_NAME, NAME1),
                        new EntityField(EntityId.TYPE_EMAIL_ADDRESS, EMAIL1),
                        new EntityField(EntityId.TYPE_PHONE_NUMBER, PHONE1)));
        contacts.put(
                CONTACT_ID2,
                Set.of(
                        new EntityField(EntityId.TYPE_NAME, NAME2),
                        new EntityField(EntityId.TYPE_EMAIL_ADDRESS, EMAIL2)));

        mDbHelper.onCreate(mDb.get());
        EntityEdgeDbHelper.insertContacts(mDb.get(), contacts);

        List<CoupledEdge> actual = new ArrayList<>();
        try (Cursor cursor = mDb.queryAll(ContactEdge.TABLE_NAME)) {
            while (cursor.moveToNext()) {
                actual.add(
                        contactEdge(
                                getLongOrNull(cursor, ContactEdge.CONTACT_ID),
                                getIntOrNull(cursor, ContactEdge.FIELD_TYPE),
                                getStringOrNull(cursor, ContactEdge.FIELD_ID)));
            }
        }
        assertThat(actual)
                .containsExactly(
                        contactEdge(CONTACT_ID1, EntityId.TYPE_NAME, NAME1),
                        contactEdge(CONTACT_ID1, EntityId.TYPE_EMAIL_ADDRESS, EMAIL1),
                        contactEdge(CONTACT_ID1, EntityId.TYPE_PHONE_NUMBER, PHONE1),
                        contactEdge(CONTACT_ID2, EntityId.TYPE_NAME, NAME2),
                        contactEdge(CONTACT_ID2, EntityId.TYPE_EMAIL_ADDRESS, EMAIL2));
    }

    @Test
    public void testInsertShortcuts() {
        mDbHelper.onCreate(mDb.get());

        // Pre-insert one app package
        ContentValues appPkgValues = new ContentValues();
        appPkgValues.put(AppPackage.NAME, APP_PKG_NAME1);
        long appPkgId1 = mDb.get().insert(AppPackage.TABLE_NAME, null, appPkgValues);

        Map<String, Map<String, Set<String>>> shortcuts =
                Map.of(
                        // 1. Shortcuts of the existing app package
                        APP_PKG_NAME1,
                        Map.of(
                                SHORTCUT_ID1, Set.of(NAME1, EMAIL1),
                                SHORTCUT_ID2, Set.of(NAME2)),
                        // 2. Shortcuts of a new app package
                        APP_PKG_NAME2,
                        Map.of(
                                SHORTCUT_ID3, Set.of(PHONE1),
                                SHORTCUT_ID4, Set.of(EMAIL2, PHONE2)));

        EntityEdgeDbHelper.insertShortcuts(mDb.get(), shortcuts);

        // Verify AppPackage table
        Map<String, Long> actualAppPkgToId = new HashMap<>();
        try (Cursor cursor = mDb.queryAll(AppPackage.TABLE_NAME)) {
            while (cursor.moveToNext()) {
                String name = getStringOrNull(cursor, AppPackage.NAME);
                long id = getLongOrNull(cursor, AppPackage._ID);
                actualAppPkgToId.put(name, id);
            }
        }
        assertThat(actualAppPkgToId.keySet()).containsExactly(APP_PKG_NAME1, APP_PKG_NAME2);
        assertThat(actualAppPkgToId.get(APP_PKG_NAME1)).isEqualTo(appPkgId1);
        long appPkgId2 = actualAppPkgToId.get(APP_PKG_NAME2);
        assertThat(appPkgId2).isNotEqualTo(appPkgId1);

        // Verify ShortcutEdge table
        List<CoupledEdge> actual = new ArrayList<>();
        try (Cursor cursor = mDb.queryAll(ShortcutEdge.TABLE_NAME)) {
            while (cursor.moveToNext()) {
                actual.add(
                        shortcutEdge(
                                getLongOrNull(cursor, ShortcutEdge.APP_PACKAGE_ID),
                                getStringOrNull(cursor, ShortcutEdge.SHORTCUT_ID),
                                getStringOrNull(cursor, ShortcutEdge.FIELD_ID)));
            }
        }
        assertThat(actual)
                .containsExactly(
                        shortcutEdge(appPkgId1, SHORTCUT_ID1, NAME1),
                        shortcutEdge(appPkgId1, SHORTCUT_ID1, EMAIL1),
                        shortcutEdge(appPkgId1, SHORTCUT_ID2, NAME2),
                        shortcutEdge(appPkgId2, SHORTCUT_ID3, PHONE1),
                        shortcutEdge(appPkgId2, SHORTCUT_ID4, EMAIL2),
                        shortcutEdge(appPkgId2, SHORTCUT_ID4, PHONE2));
    }

    @Test
    public void testDeleteByContactIds() {
        // Pre-insert contacts
        LongSparseArray<Set<EntityField>> contacts = new LongSparseArray<>();
        contacts.put(
                CONTACT_ID1,
                Set.of(
                        new EntityField(EntityId.TYPE_NAME, NAME1),
                        new EntityField(EntityId.TYPE_EMAIL_ADDRESS, EMAIL1),
                        new EntityField(EntityId.TYPE_PHONE_NUMBER, PHONE1)));
        contacts.put(
                CONTACT_ID2,
                Set.of(
                        new EntityField(EntityId.TYPE_NAME, NAME2),
                        new EntityField(EntityId.TYPE_EMAIL_ADDRESS, EMAIL2)));
        mDbHelper.onCreate(mDb.get());
        EntityEdgeDbHelper.insertContacts(mDb.get(), contacts);

        // Delete contact 1
        EntityEdgeDbHelper.deleteByContactIds(mDb.get(), Set.of(CONTACT_ID1));

        List<CoupledEdge> actual = new ArrayList<>();
        try (Cursor cursor = mDb.queryAll(ContactEdge.TABLE_NAME)) {
            while (cursor.moveToNext()) {
                actual.add(
                        contactEdge(
                                getLongOrNull(cursor, ContactEdge.CONTACT_ID),
                                getIntOrNull(cursor, ContactEdge.FIELD_TYPE),
                                getStringOrNull(cursor, ContactEdge.FIELD_ID)));
            }
        }
        assertThat(actual)
                .containsExactly(
                        contactEdge(CONTACT_ID2, EntityId.TYPE_NAME, NAME2),
                        contactEdge(CONTACT_ID2, EntityId.TYPE_EMAIL_ADDRESS, EMAIL2));

        // Delete contact 2
        EntityEdgeDbHelper.deleteByContactIds(mDb.get(), Set.of(CONTACT_ID2));

        // Verify table is empty
        assertThat(mDb.queryAll(ContactEdge.TABLE_NAME).getCount()).isEqualTo(0);
    }

    @Test
    public void testDeleteByShortcutIds() {
        // Pre-insert shortcuts
        Map<String, Map<String, Set<String>>> shortcuts =
                Map.of(
                        APP_PKG_NAME1,
                        Map.of(
                                SHORTCUT_ID1, Set.of(NAME1, EMAIL1),
                                SHORTCUT_ID2, Set.of(NAME2)),
                        APP_PKG_NAME2,
                        Map.of(
                                SHORTCUT_ID3, Set.of(PHONE1),
                                SHORTCUT_ID4, Set.of(EMAIL2, PHONE2)));

        mDbHelper.onCreate(mDb.get());
        EntityEdgeDbHelper.insertShortcuts(mDb.get(), shortcuts);

        // Get app package IDs
        Map<String, Long> appPkgToId = new HashMap<>();
        try (Cursor cursor = mDb.queryAll(AppPackage.TABLE_NAME)) {
            while (cursor.moveToNext()) {
                String name = getStringOrNull(cursor, AppPackage.NAME);
                long id = getLongOrNull(cursor, AppPackage._ID);
                appPkgToId.put(name, id);
            }
        }
        long appPkgId1 = appPkgToId.get(APP_PKG_NAME1);
        long appPkgId2 = appPkgToId.get(APP_PKG_NAME2);

        // Delete shortcut 1 and 3
        EntityEdgeDbHelper.deleteByShortcutIds(
                mDb.get(),
                Map.of(APP_PKG_NAME1, Set.of(SHORTCUT_ID1), APP_PKG_NAME2, Set.of(SHORTCUT_ID3)));

        List<CoupledEdge> actual = new ArrayList<>();
        try (Cursor cursor = mDb.queryAll(ShortcutEdge.TABLE_NAME)) {
            while (cursor.moveToNext()) {
                actual.add(
                        shortcutEdge(
                                getLongOrNull(cursor, ShortcutEdge.APP_PACKAGE_ID),
                                getStringOrNull(cursor, ShortcutEdge.SHORTCUT_ID),
                                getStringOrNull(cursor, ShortcutEdge.FIELD_ID)));
            }
        }
        assertThat(actual)
                .containsExactly(
                        shortcutEdge(appPkgId1, SHORTCUT_ID2, NAME2),
                        shortcutEdge(appPkgId2, SHORTCUT_ID4, EMAIL2),
                        shortcutEdge(appPkgId2, SHORTCUT_ID4, PHONE2));

        // Delete shortcut 4
        EntityEdgeDbHelper.deleteByShortcutIds(
                mDb.get(), Map.of(APP_PKG_NAME2, Set.of(SHORTCUT_ID4)));

        actual.clear();
        try (Cursor cursor = mDb.queryAll(ShortcutEdge.TABLE_NAME)) {
            while (cursor.moveToNext()) {
                actual.add(
                        shortcutEdge(
                                getLongOrNull(cursor, ShortcutEdge.APP_PACKAGE_ID),
                                getStringOrNull(cursor, ShortcutEdge.SHORTCUT_ID),
                                getStringOrNull(cursor, ShortcutEdge.FIELD_ID)));
            }
        }
        assertThat(actual).containsExactly(shortcutEdge(appPkgId1, SHORTCUT_ID2, NAME2));

        // Delete shortcut 2
        EntityEdgeDbHelper.deleteByShortcutIds(
                mDb.get(), Map.of(APP_PKG_NAME1, Set.of(SHORTCUT_ID2)));

        assertThat(mDb.queryAll(ShortcutEdge.TABLE_NAME).getCount()).isEqualTo(0);
        assertThat(mDb.queryAll(AppPackage.TABLE_NAME).getCount()).isEqualTo(appPkgToId.size());
    }

    @Test
    public void testDeleteByAppPackages() {
        // Pre-insert shortcuts
        Map<String, Map<String, Set<String>>> shortcuts =
                Map.of(
                        APP_PKG_NAME1,
                        Map.of(
                                SHORTCUT_ID1, Set.of(NAME1, EMAIL1),
                                SHORTCUT_ID2, Set.of(NAME2)),
                        APP_PKG_NAME2,
                        Map.of(
                                SHORTCUT_ID3, Set.of(PHONE1),
                                SHORTCUT_ID4, Set.of(EMAIL2, PHONE2)));

        mDbHelper.onCreate(mDb.get());
        EntityEdgeDbHelper.insertShortcuts(mDb.get(), shortcuts);

        // Get app package IDs
        Map<String, Long> appPkgToId = new HashMap<>();
        try (Cursor cursor = mDb.queryAll(AppPackage.TABLE_NAME)) {
            while (cursor.moveToNext()) {
                String name = getStringOrNull(cursor, AppPackage.NAME);
                long id = getLongOrNull(cursor, AppPackage._ID);
                appPkgToId.put(name, id);
            }
        }
        long appPkgId2 = appPkgToId.get(APP_PKG_NAME2);

        // Delete app package 1
        EntityEdgeDbHelper.deleteByAppPackages(mDb.get(), Set.of(APP_PKG_NAME1));

        List<CoupledEdge> actual = new ArrayList<>();
        try (Cursor cursor = mDb.queryAll(ShortcutEdge.TABLE_NAME)) {
            while (cursor.moveToNext()) {
                actual.add(
                        shortcutEdge(
                                getLongOrNull(cursor, ShortcutEdge.APP_PACKAGE_ID),
                                getStringOrNull(cursor, ShortcutEdge.SHORTCUT_ID),
                                getStringOrNull(cursor, ShortcutEdge.FIELD_ID)));
            }
        }
        assertThat(actual)
                .containsExactly(
                        shortcutEdge(appPkgId2, SHORTCUT_ID3, PHONE1),
                        shortcutEdge(appPkgId2, SHORTCUT_ID4, EMAIL2),
                        shortcutEdge(appPkgId2, SHORTCUT_ID4, PHONE2));

        // Delete app package 2
        EntityEdgeDbHelper.deleteByAppPackages(mDb.get(), Set.of(APP_PKG_NAME2));

        assertThat(mDb.queryAll(ShortcutEdge.TABLE_NAME).getCount()).isEqualTo(0);
        assertThat(mDb.queryAll(AppPackage.TABLE_NAME).getCount()).isEqualTo(0);
    }

    @Test
    public void testGetContactCentricEdges() {
        LongSparseArray<Set<EntityField>> contacts = new LongSparseArray<>();
        contacts.put(
                CONTACT_ID1,
                Set.of(
                        new EntityField(EntityId.TYPE_NAME, NAME1),
                        new EntityField(EntityId.TYPE_EMAIL_ADDRESS, EMAIL1)));
        contacts.put(CONTACT_ID2, Set.of(new EntityField(EntityId.TYPE_PHONE_NUMBER, PHONE1)));
        contacts.put(CONTACT_ID3, Set.of(new EntityField(EntityId.TYPE_NAME, NAME2)));
        Map<String, Map<String, Set<String>>> shortcuts =
                Map.of(
                        APP_PKG_NAME1,
                        Map.of(
                                SHORTCUT_ID1, Set.of(NAME1, EMAIL1),
                                SHORTCUT_ID2, Set.of(EMAIL1)),
                        APP_PKG_NAME2,
                        Map.of(
                                SHORTCUT_ID3, Set.of(PHONE1),
                                SHORTCUT_ID4, Set.of(PHONE2)));

        mDbHelper.onCreate(mDb.get());
        EntityEdgeDbHelper.insertContacts(mDb.get(), contacts);
        EntityEdgeDbHelper.insertShortcuts(mDb.get(), shortcuts);

        // Query by contact ID
        Set<CoupledEdge> actual =
                EntityEdgeDbHelper.getContactCentricEdges(
                        mDb.get(),
                        /* contactIds= */ Set.of(CONTACT_ID1, CONTACT_ID2),
                        /* fieldIds= */ Set.of(NAME2));

        assertThat(actual)
                .containsExactly(
                        new CoupledEdge(
                                CONTACT_ID1,
                                EntityId.TYPE_NAME,
                                NAME1,
                                SHORTCUT_ID1,
                                APP_PKG_NAME1),
                        new CoupledEdge(
                                CONTACT_ID1,
                                EntityId.TYPE_EMAIL_ADDRESS,
                                EMAIL1,
                                SHORTCUT_ID1,
                                APP_PKG_NAME1),
                        new CoupledEdge(
                                CONTACT_ID1,
                                EntityId.TYPE_EMAIL_ADDRESS,
                                EMAIL1,
                                SHORTCUT_ID2,
                                APP_PKG_NAME1),
                        new CoupledEdge(
                                CONTACT_ID2,
                                EntityId.TYPE_PHONE_NUMBER,
                                PHONE1,
                                SHORTCUT_ID3,
                                APP_PKG_NAME2),
                        new CoupledEdge(
                                CONTACT_ID3,
                                EntityId.TYPE_NAME,
                                NAME2,
                                /* shortcutId= */ null,
                                /* appPackageName= */ null));
    }

    @Test
    public void testGetShortcutCentricEdges() {
        LongSparseArray<Set<EntityField>> contacts = new LongSparseArray<>();
        contacts.put(
                CONTACT_ID1,
                Set.of(
                        new EntityField(EntityId.TYPE_NAME, NAME1),
                        new EntityField(EntityId.TYPE_EMAIL_ADDRESS, EMAIL1)));
        contacts.put(CONTACT_ID2, Set.of(new EntityField(EntityId.TYPE_PHONE_NUMBER, PHONE1)));
        contacts.put(CONTACT_ID3, Set.of(new EntityField(EntityId.TYPE_NAME, NAME2)));
        Map<String, Map<String, Set<String>>> shortcuts =
                Map.of(
                        APP_PKG_NAME1,
                        Map.of(
                                SHORTCUT_ID1, Set.of(NAME1, EMAIL1),
                                SHORTCUT_ID2, Set.of(EMAIL1)),
                        APP_PKG_NAME2,
                        Map.of(
                                SHORTCUT_ID3, Set.of(PHONE1),
                                SHORTCUT_ID4, Set.of(PHONE2)));

        mDbHelper.onCreate(mDb.get());
        EntityEdgeDbHelper.insertContacts(mDb.get(), contacts);
        EntityEdgeDbHelper.insertShortcuts(mDb.get(), shortcuts);

        // Query by shortcut ID
        Set<CoupledEdge> actual =
                EntityEdgeDbHelper.getShortcutCentricEdges(
                        mDb.get(),
                        /* shortcutIds= */ Map.of(
                                APP_PKG_NAME1,
                                Set.of(SHORTCUT_ID1, SHORTCUT_ID2),
                                APP_PKG_NAME2,
                                Set.of(SHORTCUT_ID3, SHORTCUT_ID4)),
                        /* fieldIds= */ Set.of(PHONE2));

        assertThat(actual)
                .containsExactly(
                        new CoupledEdge(
                                CONTACT_ID1,
                                EntityId.TYPE_NAME,
                                NAME1,
                                SHORTCUT_ID1,
                                APP_PKG_NAME1),
                        new CoupledEdge(
                                CONTACT_ID1,
                                EntityId.TYPE_EMAIL_ADDRESS,
                                EMAIL1,
                                SHORTCUT_ID1,
                                APP_PKG_NAME1),
                        new CoupledEdge(
                                CONTACT_ID1,
                                EntityId.TYPE_EMAIL_ADDRESS,
                                EMAIL1,
                                SHORTCUT_ID2,
                                APP_PKG_NAME1),
                        new CoupledEdge(
                                CONTACT_ID2,
                                EntityId.TYPE_PHONE_NUMBER,
                                PHONE1,
                                SHORTCUT_ID3,
                                APP_PKG_NAME2),
                        new CoupledEdge(
                                /* contactId= */ null,
                                /* fieldType= */ null,
                                PHONE2,
                                SHORTCUT_ID4,
                                APP_PKG_NAME2));
    }

    @Test
    public void testGetShortcutAppEdges() {
        LongSparseArray<Set<EntityField>> contacts = new LongSparseArray<>();
        contacts.put(
                CONTACT_ID1,
                Set.of(
                        new EntityField(EntityId.TYPE_NAME, NAME1),
                        new EntityField(EntityId.TYPE_EMAIL_ADDRESS, EMAIL1)));
        contacts.put(CONTACT_ID2, Set.of(new EntityField(EntityId.TYPE_PHONE_NUMBER, PHONE1)));

        Map<String, Map<String, Set<String>>> shortcuts =
                Map.of(
                        APP_PKG_NAME1,
                        Map.of(
                                SHORTCUT_ID1, Set.of(NAME1, EMAIL1),
                                SHORTCUT_ID2, Set.of(EMAIL1)),
                        APP_PKG_NAME2,
                        Map.of(
                                SHORTCUT_ID3, Set.of(PHONE1),
                                SHORTCUT_ID4, Set.of(PHONE2)));

        mDbHelper.onCreate(mDb.get());
        EntityEdgeDbHelper.insertContacts(mDb.get(), contacts);
        EntityEdgeDbHelper.insertShortcuts(mDb.get(), shortcuts);

        // Query by app package name only (expecting contact fields to be null)
        Set<CoupledEdge> actual =
                EntityEdgeDbHelper.getShortcutAppEdges(mDb.get(), Set.of(APP_PKG_NAME1));

        assertThat(actual)
                .containsExactly(
                        new CoupledEdge(
                                /* contactId= */ null,
                                /* fieldType= */ null,
                                /* fieldId= */ null,
                                SHORTCUT_ID1,
                                APP_PKG_NAME1),
                        new CoupledEdge(
                                /* contactId= */ null,
                                /* fieldType= */ null,
                                /* fieldId= */ null,
                                SHORTCUT_ID2,
                                APP_PKG_NAME1));
    }

    @Test
    public void testWritableTransaction() {
        EntityEdgeDbHelper helper = new EntityEdgeDbHelper(mSystemContext, /* dbPath= */ null);

        // Insert 2 contacts and then delete 1
        Set<CoupledEdge> result =
                helper.writableTransaction(
                        db -> {
                            helper.onCreate(db);

                            // Pre-insert contacts
                            LongSparseArray<Set<EntityField>> contacts = new LongSparseArray<>();
                            contacts.put(
                                    CONTACT_ID1,
                                    Set.of(
                                            new EntityField(EntityId.TYPE_NAME, NAME1),
                                            new EntityField(EntityId.TYPE_EMAIL_ADDRESS, EMAIL1),
                                            new EntityField(EntityId.TYPE_PHONE_NUMBER, PHONE1)));
                            contacts.put(
                                    CONTACT_ID2,
                                    Set.of(
                                            new EntityField(EntityId.TYPE_NAME, NAME2),
                                            new EntityField(EntityId.TYPE_EMAIL_ADDRESS, EMAIL2)));
                            EntityEdgeDbHelper.insertContacts(db, contacts);

                            // Delete contact 1
                            EntityEdgeDbHelper.deleteByContactIds(db, Set.of(CONTACT_ID1));

                            return EntityEdgeDbHelper.getContactCentricEdges(
                                    db, /* contactIds= */ Set.of(), /* fieldIds= */ Set.of());
                        });

        // Verify that only contact 2 remains
        assertThat(result)
                .containsExactly(
                        contactEdge(CONTACT_ID2, EntityId.TYPE_NAME, NAME2),
                        contactEdge(CONTACT_ID2, EntityId.TYPE_EMAIL_ADDRESS, EMAIL2));
    }

    @Test
    public void testWritableTransaction_rollbackOnException() {
        EntityEdgeDbHelper helper = new EntityEdgeDbHelper(mSystemContext, /* dbPath= */ null);

        helper.writableTransaction(
                db -> {
                    helper.onCreate(db);

                    LongSparseArray<Set<EntityField>> contacts = new LongSparseArray<>();
                    contacts.put(CONTACT_ID1, Set.of(new EntityField(EntityId.TYPE_NAME, NAME1)));
                    EntityEdgeDbHelper.insertContacts(db, contacts);

                    throw new RuntimeException("Test Exception");
                });

        // Verify that the contact was not inserted
        Set<CoupledEdge> result =
                EntityEdgeDbHelper.getContactCentricEdges(
                        helper.getReadableDatabase(),
                        /* contactIds= */ Set.of(),
                        /* fieldIds= */ Set.of());
        assertThat(result).isEmpty();
    }

    @Test
    public void testReadOnlyTransaction() {
        EntityEdgeDbHelper helper = new EntityEdgeDbHelper(mSystemContext, /* dbPath= */ null);

        helper.writableTransaction(
                db -> {
                    helper.onCreate(db);

                    LongSparseArray<Set<EntityField>> contacts = new LongSparseArray<>();
                    contacts.put(CONTACT_ID1, Set.of(new EntityField(EntityId.TYPE_NAME, NAME1)));
                    contacts.put(CONTACT_ID2, Set.of(new EntityField(EntityId.TYPE_NAME, NAME2)));
                    EntityEdgeDbHelper.insertContacts(db, contacts);

                    Map<String, Map<String, Set<String>>> shortcuts =
                            Map.of(
                                    APP_PKG_NAME1,
                                    Map.of(SHORTCUT_ID1, Set.of(NAME1)),
                                    APP_PKG_NAME2,
                                    Map.of(SHORTCUT_ID2, Set.of(PHONE1)));
                    EntityEdgeDbHelper.insertShortcuts(db, shortcuts);

                    Void res = null;
                    return res;
                });

        Set<CoupledEdge> result =
                helper.readOnlyTransaction(
                        db -> {
                            Set<CoupledEdge> edges = new HashSet<>();
                            edges.addAll(
                                    EntityEdgeDbHelper.getContactCentricEdges(
                                            db,
                                            /* contactIds= */ Set.of(),
                                            /* fieldIds= */ Set.of()));
                            edges.addAll(
                                    EntityEdgeDbHelper.getShortcutCentricEdges(
                                            db,
                                            /* shortcutIds= */ Map.of(),
                                            /* fieldIds= */ Set.of()));
                            return edges;
                        });

        assertThat(result)
                .containsExactly(
                        new CoupledEdge(
                                CONTACT_ID1,
                                EntityId.TYPE_NAME,
                                NAME1,
                                SHORTCUT_ID1,
                                APP_PKG_NAME1),
                        new CoupledEdge(
                                CONTACT_ID2,
                                EntityId.TYPE_NAME,
                                NAME2,
                                /* shortcutId= */ null,
                                /* appPackageName= */ null),
                        new CoupledEdge(
                                /* contactId= */ null,
                                /* fieldType= */ null,
                                PHONE1,
                                SHORTCUT_ID2,
                                APP_PKG_NAME2));
    }
}
