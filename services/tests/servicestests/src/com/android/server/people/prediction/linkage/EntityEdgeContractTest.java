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

import android.app.people.EntityId;
import android.app.people.flags.Flags;
import android.content.ContentValues;
import android.database.Cursor;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.people.prediction.linkage.EntityEdgeContract.AppPackage;
import com.android.server.people.prediction.linkage.EntityEdgeContract.ContactEdge;
import com.android.server.people.prediction.linkage.EntityEdgeContract.CoupledEdge;
import com.android.server.people.prediction.linkage.EntityEdgeContract.ShortcutEdge;

import java.util.HashSet;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_PWM_SERVICE)
@RunWith(AndroidJUnit4.class)
public final class EntityEdgeContractTest {
    private static final long CONTACT_ID1 = 1001;
    private static final long CONTACT_ID2 = 1002;
    private static final long CONTACT_ID3 = 1003;
    private static final String NAME1 = "John Doe";
    private static final String NAME2 = "Jane Doe";
    private static final String EMAIL1 = "email@example.com";
    private static final String PHONE1 = "123456789";
    private static final String PHONE2 = "987654321";
    private static final String APP_PKG_NAME1 = "com.test.app1";
    private static final String APP_PKG_NAME2 = "com.test.app2";
    private static final String SHORTCUT_ID1 = "sc_1";
    private static final String SHORTCUT_ID2 = "sc_2";
    private static final String SHORTCUT_ID3 = "sc_3";
    private static final String SHORTCUT_ID4 = "sc_4";

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private TestDatabase testDb;

    @Before
    public void setUp() {
        testDb = new TestDatabase();
    }

    @After
    public void tearDown() {
        testDb.close();
    }

    private void insertAllEdges() {
        // Insert mock data: contact edges
        // Contact 1: one name and one email, each joinable to a different shortcut
        ContentValues contactEdge1 = new ContentValues();
        contactEdge1.put(ContactEdge.CONTACT_ID, CONTACT_ID1);
        contactEdge1.put(ContactEdge.FIELD_TYPE, EntityId.TYPE_NAME);
        contactEdge1.put(ContactEdge.FIELD_ID, NAME1);
        testDb.get().insert(ContactEdge.TABLE_NAME, null, contactEdge1);
        ContentValues contactEdge2 = new ContentValues();
        contactEdge2.put(ContactEdge.CONTACT_ID, CONTACT_ID1);
        contactEdge2.put(ContactEdge.FIELD_TYPE, EntityId.TYPE_EMAIL_ADDRESS);
        contactEdge2.put(ContactEdge.FIELD_ID, EMAIL1);
        testDb.get().insert(ContactEdge.TABLE_NAME, null, contactEdge2);
        // Contact 2: one phone joinable to a shortcut
        ContentValues contactEdge3 = new ContentValues();
        contactEdge3.put(ContactEdge.CONTACT_ID, CONTACT_ID2);
        contactEdge3.put(ContactEdge.FIELD_TYPE, EntityId.TYPE_PHONE_NUMBER);
        contactEdge3.put(ContactEdge.FIELD_ID, PHONE1);
        testDb.get().insert(ContactEdge.TABLE_NAME, null, contactEdge3);
        // Contact 3: one name, not joinable to any shortcut
        ContentValues contactEdge4 = new ContentValues();
        contactEdge4.put(ContactEdge.CONTACT_ID, CONTACT_ID3);
        contactEdge4.put(ContactEdge.FIELD_TYPE, EntityId.TYPE_NAME);
        contactEdge4.put(ContactEdge.FIELD_ID, NAME2);
        testDb.get().insert(ContactEdge.TABLE_NAME, null, contactEdge4);

        // Insert mock data: app packages
        ContentValues pkg1 = new ContentValues();
        pkg1.put(AppPackage.NAME, APP_PKG_NAME1);
        long pkgId1 = testDb.get().insert(AppPackage.TABLE_NAME, null, pkg1);
        ContentValues pkg2 = new ContentValues();
        pkg2.put(AppPackage.NAME, APP_PKG_NAME2);
        long pkgId2 = testDb.get().insert(AppPackage.TABLE_NAME, null, pkg2);

        // Insert mock data: shortcut edges
        // Shortcut 1: links to contact 1 via name1
        ContentValues shortcutEdge1 = new ContentValues();
        shortcutEdge1.put(ShortcutEdge.APP_PACKAGE_ID, pkgId1);
        shortcutEdge1.put(ShortcutEdge.SHORTCUT_ID, SHORTCUT_ID1);
        shortcutEdge1.put(ShortcutEdge.FIELD_ID, NAME1);
        testDb.get().insert(ShortcutEdge.TABLE_NAME, null, shortcutEdge1);
        // Shortcut 2: links to contact 1 via email1
        ContentValues shortcutEdge2 = new ContentValues();
        shortcutEdge2.put(ShortcutEdge.APP_PACKAGE_ID, pkgId1);
        shortcutEdge2.put(ShortcutEdge.SHORTCUT_ID, SHORTCUT_ID2);
        shortcutEdge2.put(ShortcutEdge.FIELD_ID, EMAIL1);
        testDb.get().insert(ShortcutEdge.TABLE_NAME, null, shortcutEdge2);
        // Shortcut 3: links to contact 2 via phone1
        ContentValues shortcutEdge3 = new ContentValues();
        shortcutEdge3.put(ShortcutEdge.APP_PACKAGE_ID, pkgId2);
        shortcutEdge3.put(ShortcutEdge.SHORTCUT_ID, SHORTCUT_ID3);
        shortcutEdge3.put(ShortcutEdge.FIELD_ID, PHONE1);
        testDb.get().insert(ShortcutEdge.TABLE_NAME, null, shortcutEdge3);
        // Shortcut 4: does not link to any contact
        ContentValues shortcutEdge4 = new ContentValues();
        shortcutEdge4.put(ShortcutEdge.APP_PACKAGE_ID, pkgId2);
        shortcutEdge4.put(ShortcutEdge.SHORTCUT_ID, SHORTCUT_ID4);
        shortcutEdge4.put(ShortcutEdge.FIELD_ID, PHONE2);
        testDb.get().insert(ShortcutEdge.TABLE_NAME, null, shortcutEdge4);
    }

    @Test
    public void testContactEdgeSchema() {
        int contactId = 101;
        String email = "email1@test.com";

        // Verify table creation
        testDb.get().execSQL(ContactEdge.SQL_CREATE_TABLE);
        for (String indexSql : ContactEdge.SQL_CREATE_INDICES) {
            testDb.get().execSQL(indexSql);
        }
        assertThat(testDb.hasTable(ContactEdge.TABLE_NAME)).isTrue();
        assertThat(testDb.hasIndex(ContactEdge.TABLE_NAME, CEDGE_CONTACT_ID_IDX)).isTrue();
        assertThat(testDb.hasIndex(ContactEdge.TABLE_NAME, CEDGE_FIELD_ID_IDX)).isTrue();

        // Verify insertion
        ContentValues values = new ContentValues();
        values.put(ContactEdge.CONTACT_ID, contactId);
        values.put(ContactEdge.FIELD_TYPE, EntityId.TYPE_EMAIL_ADDRESS);
        values.put(ContactEdge.FIELD_ID, email);
        long rowId = testDb.get().insert(ContactEdge.TABLE_NAME, null, values);

        // Verify querying
        try (Cursor cursor = testDb.queryAll(ContactEdge.TABLE_NAME)) {
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(getIntOrNull(cursor, ContactEdge._ID)).isEqualTo(rowId);
            assertThat(getIntOrNull(cursor, ContactEdge.CONTACT_ID)).isEqualTo(contactId);
            assertThat(getIntOrNull(cursor, ContactEdge.FIELD_TYPE))
                    .isEqualTo(EntityId.TYPE_EMAIL_ADDRESS);
            assertThat(getStringOrNull(cursor, ContactEdge.FIELD_ID)).isEqualTo(email);
        }

        // Verify table dropping
        testDb.get().execSQL(ContactEdge.SQL_DROP_TABLE);
        assertThat(testDb.hasTable(ContactEdge.TABLE_NAME)).isFalse();
        assertThat(testDb.hasIndex(ContactEdge.TABLE_NAME, CEDGE_CONTACT_ID_IDX)).isFalse();
        assertThat(testDb.hasIndex(ContactEdge.TABLE_NAME, CEDGE_FIELD_ID_IDX)).isFalse();
    }

    @Test
    public void testContactEdgeSchema_rowsWithNullValuesIgnored() {
        Integer contactId = 101;
        String email = "email1@test.com";

        testDb.get().execSQL(ContactEdge.SQL_CREATE_TABLE);

        // Contact id is null.
        ContentValues values1 = new ContentValues();
        values1.put(ContactEdge.CONTACT_ID, (Integer) null);
        values1.put(ContactEdge.FIELD_TYPE, EntityId.TYPE_EMAIL_ADDRESS);
        values1.put(ContactEdge.FIELD_ID, email);
        // Field type is null.
        ContentValues values2 = new ContentValues();
        values2.put(ContactEdge.CONTACT_ID, contactId);
        values2.put(ContactEdge.FIELD_TYPE, (Integer) null);
        values2.put(ContactEdge.FIELD_ID, email);
        // Field id is null.
        ContentValues values3 = new ContentValues();
        values3.put(ContactEdge.CONTACT_ID, contactId);
        values3.put(ContactEdge.FIELD_TYPE, EntityId.TYPE_EMAIL_ADDRESS);
        values3.put(ContactEdge.FIELD_ID, (String) null);
        testDb.get().insert(ContactEdge.TABLE_NAME, null, values1);
        testDb.get().insert(ContactEdge.TABLE_NAME, null, values2);
        testDb.get().insert(ContactEdge.TABLE_NAME, null, values3);

        try (Cursor cursor = testDb.queryAll(ContactEdge.TABLE_NAME)) {
            assertThat(cursor.getCount()).isEqualTo(0);
        }
    }

    @Test
    public void testShortcutEdgeSchema() {
        int appPackageId = 42;
        String shortcutId = "shortcut_id_123";
        String email = "email1@test.com";

        // Verify table creation
        testDb.get().execSQL(ShortcutEdge.SQL_CREATE_TABLE);
        for (String indexSql : ShortcutEdge.SQL_CREATE_INDICES) {
            testDb.get().execSQL(indexSql);
        }
        assertThat(testDb.hasTable(ShortcutEdge.TABLE_NAME)).isTrue();
        assertThat(testDb.hasIndex(ShortcutEdge.TABLE_NAME, SEDGE_SHORTCUT_ID_IDX)).isTrue();
        assertThat(testDb.hasIndex(ShortcutEdge.TABLE_NAME, SEDGE_FIELD_ID_IDX)).isTrue();

        // Verify insertion
        ContentValues values = new ContentValues();
        values.put(ShortcutEdge.APP_PACKAGE_ID, appPackageId);
        values.put(ShortcutEdge.SHORTCUT_ID, shortcutId);
        values.put(ShortcutEdge.FIELD_ID, email);
        long rowId = testDb.get().insert(ShortcutEdge.TABLE_NAME, null, values);

        // Verify querying
        try (Cursor cursor = testDb.queryAll(ShortcutEdge.TABLE_NAME)) {
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(getIntOrNull(cursor, ShortcutEdge._ID)).isEqualTo(rowId);
            assertThat(getIntOrNull(cursor, ShortcutEdge.APP_PACKAGE_ID)).isEqualTo(appPackageId);
            assertThat(getStringOrNull(cursor, ShortcutEdge.SHORTCUT_ID)).isEqualTo(shortcutId);
            assertThat(getStringOrNull(cursor, ShortcutEdge.FIELD_ID)).isEqualTo(email);
        }

        // Verify table dropping
        testDb.get().execSQL(ShortcutEdge.SQL_DROP_TABLE);
        assertThat(testDb.hasTable(ShortcutEdge.TABLE_NAME)).isFalse();
        assertThat(testDb.hasIndex(ShortcutEdge.TABLE_NAME, SEDGE_SHORTCUT_ID_IDX)).isFalse();
        assertThat(testDb.hasIndex(ShortcutEdge.TABLE_NAME, SEDGE_FIELD_ID_IDX)).isFalse();
    }

    @Test
    public void testShortcutEdgeSchema_rowsWithNullValuesIgnored() {
        int appPackageId = 42;
        String shortcutId = "shortcut_id_123";
        String email = "email1@test.com";

        testDb.get().execSQL(ShortcutEdge.SQL_CREATE_TABLE);

        // App package id is null.
        ContentValues values1 = new ContentValues();
        values1.put(ShortcutEdge.APP_PACKAGE_ID, (Integer) null);
        values1.put(ShortcutEdge.SHORTCUT_ID, shortcutId);
        values1.put(ShortcutEdge.FIELD_ID, email);
        // Shortcut id is null.
        ContentValues values2 = new ContentValues();
        values2.put(ShortcutEdge.APP_PACKAGE_ID, appPackageId);
        values2.put(ShortcutEdge.SHORTCUT_ID, (String) null);
        values2.put(ShortcutEdge.FIELD_ID, email);
        // Field id is null.
        ContentValues values3 = new ContentValues();
        values3.put(ShortcutEdge.APP_PACKAGE_ID, appPackageId);
        values3.put(ShortcutEdge.SHORTCUT_ID, shortcutId);
        values3.put(ShortcutEdge.FIELD_ID, (String) null);
        testDb.get().insert(ShortcutEdge.TABLE_NAME, null, values1);
        testDb.get().insert(ShortcutEdge.TABLE_NAME, null, values2);
        testDb.get().insert(ShortcutEdge.TABLE_NAME, null, values3);

        try (Cursor cursor = testDb.queryAll(ShortcutEdge.TABLE_NAME)) {
            assertThat(cursor.getCount()).isEqualTo(0);
        }
    }

    @Test
    public void testAppPackageSchema() {
        String appPackageName = "com.android.test.app";

        // Verify table creation
        testDb.get().execSQL(AppPackage.SQL_CREATE_TABLE);
        assertThat(testDb.hasTable(AppPackage.TABLE_NAME)).isTrue();

        // Verify insertion
        ContentValues values = new ContentValues();
        values.put(AppPackage.NAME, appPackageName);
        long rowId = testDb.get().insert(AppPackage.TABLE_NAME, null, values);

        // Verify querying
        try (Cursor cursor = testDb.queryAll(AppPackage.TABLE_NAME)) {
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(getIntOrNull(cursor, AppPackage._ID)).isEqualTo(rowId);
            assertThat(getStringOrNull(cursor, AppPackage.NAME)).isEqualTo(appPackageName);
        }

        // Verify table dropping
        testDb.get().execSQL(AppPackage.SQL_DROP_TABLE);
        assertThat(testDb.hasTable(AppPackage.TABLE_NAME)).isFalse();
    }

    @Test
    public void testAppPackageSchema_rowsWithNullValuesIgnored() {
        testDb.get().execSQL(AppPackage.SQL_CREATE_TABLE);

        // App package name is null.
        ContentValues values = new ContentValues();
        values.put(AppPackage.NAME, (String) null);
        testDb.get().insert(AppPackage.TABLE_NAME, null, values);

        try (Cursor cursor = testDb.queryAll(AppPackage.TABLE_NAME)) {
            assertThat(cursor.getCount()).isEqualTo(0);
        }
    }

    @Test
    public void testAppPackageSchema_duplicateIgnored() {
        String appPackageName = "com.android.test.app";

        testDb.get().execSQL(AppPackage.SQL_CREATE_TABLE);
        ContentValues values = new ContentValues();
        values.put(AppPackage.NAME, appPackageName);
        long rowId = testDb.get().insert(AppPackage.TABLE_NAME, null, values);
        // Insert again.
        testDb.get().insert(AppPackage.TABLE_NAME, null, values);

        try (Cursor cursor = testDb.queryAll(AppPackage.TABLE_NAME)) {
            assertThat(cursor.getCount()).isEqualTo(1);
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(getIntOrNull(cursor, AppPackage._ID)).isEqualTo(rowId);
            assertThat(getStringOrNull(cursor, AppPackage.NAME)).isEqualTo(appPackageName);
        }
    }

    @Test
    public void testCoupledEdge_contactToShortcutTable() {
        // Create tables and insert edges.
        testDb.get().execSQL(AppPackage.SQL_CREATE_TABLE);
        testDb.get().execSQL(ContactEdge.SQL_CREATE_TABLE);
        testDb.get().execSQL(ShortcutEdge.SQL_CREATE_TABLE);
        insertAllEdges();

        // Query CONTACT_TO_SHORTCUT_TABLE
        Set<CoupledEdge> edges = new HashSet<>();
        try (Cursor cursor = testDb.get().rawQuery(CoupledEdge.CONTACT_TO_SHORTCUT_TABLE, null)) {
            while (cursor.moveToNext()) {
                Long contactId = getLongOrNull(cursor, ContactEdge.CONTACT_ID);
                Integer fieldType = getIntOrNull(cursor, ContactEdge.FIELD_TYPE);
                String fieldId = getStringOrNull(cursor, ContactEdge.FIELD_ID);
                String shortcutId = getStringOrNull(cursor, ShortcutEdge.SHORTCUT_ID);
                String appPkgName = getStringOrNull(cursor, AppPackage.NAME);
                edges.add(new CoupledEdge(contactId, fieldType, fieldId, shortcutId, appPkgName));
            }
        }

        // Verify edges
        assertThat(edges)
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
    public void testShortcutToContactLinkageTable() {
        // Create tables and insert edges.
        testDb.get().execSQL(AppPackage.SQL_CREATE_TABLE);
        testDb.get().execSQL(ContactEdge.SQL_CREATE_TABLE);
        testDb.get().execSQL(ShortcutEdge.SQL_CREATE_TABLE);
        insertAllEdges();

        // Query CONTACT_TO_SHORTCUT_TABLE
        Set<CoupledEdge> edges = new HashSet<>();
        try (Cursor cursor = testDb.get().rawQuery(CoupledEdge.SHORTCUT_TO_CONTACT_TABLE, null)) {
            while (cursor.moveToNext()) {
                Long contactId = getLongOrNull(cursor, ContactEdge.CONTACT_ID);
                Integer fieldType = getIntOrNull(cursor, ContactEdge.FIELD_TYPE);
                String fieldId = getStringOrNull(cursor, ContactEdge.FIELD_ID);
                String shortcutId = getStringOrNull(cursor, ShortcutEdge.SHORTCUT_ID);
                String appPkgName = getStringOrNull(cursor, AppPackage.NAME);
                edges.add(new CoupledEdge(contactId, fieldType, fieldId, shortcutId, appPkgName));
            }
        }

        // Verify edges
        assertThat(edges)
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
    public void testShortcutToAppLinkageTable() {
        // Create tables and insert edges.
        testDb.get().execSQL(AppPackage.SQL_CREATE_TABLE);
        testDb.get().execSQL(ContactEdge.SQL_CREATE_TABLE);
        testDb.get().execSQL(ShortcutEdge.SQL_CREATE_TABLE);
        insertAllEdges();

        // Query SHORTCUT_TO_APP_TABLE
        Set<CoupledEdge> edges = new HashSet<>();
        try (Cursor cursor = testDb.get().rawQuery(CoupledEdge.SHORTCUT_TO_APP_TABLE, null)) {
            while (cursor.moveToNext()) {
                Long contactId = getLongOrNull(cursor, ContactEdge.CONTACT_ID);
                Integer fieldType = getIntOrNull(cursor, ContactEdge.FIELD_TYPE);
                String fieldId = getStringOrNull(cursor, ContactEdge.FIELD_ID);
                String shortcutId = getStringOrNull(cursor, ShortcutEdge.SHORTCUT_ID);
                String appPkgName = getStringOrNull(cursor, AppPackage.NAME);
                edges.add(new CoupledEdge(contactId, fieldType, fieldId, shortcutId, appPkgName));
            }
        }

        // Verify edges (expecting all contact details and field IDs to be null)
        assertThat(edges)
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
                                APP_PKG_NAME1),
                        new CoupledEdge(
                                /* contactId= */ null,
                                /* fieldType= */ null,
                                /* fieldId= */ null,
                                SHORTCUT_ID3,
                                APP_PKG_NAME2),
                        new CoupledEdge(
                                /* contactId= */ null,
                                /* fieldType= */ null,
                                /* fieldId= */ null,
                                SHORTCUT_ID4,
                                APP_PKG_NAME2));
    }
}
