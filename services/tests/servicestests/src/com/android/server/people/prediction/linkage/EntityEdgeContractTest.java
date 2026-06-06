/**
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

import static com.android.server.people.prediction.linkage.TestDatabase.APP_PACKAGE_TABLE;
import static com.android.server.people.prediction.linkage.TestDatabase.CONTACT_EDGE_TABLE;
import static com.android.server.people.prediction.linkage.TestDatabase.SHORTCUT_EDGE_TABLE;
import static com.android.server.people.prediction.linkage.TestDatabase.CEDGE_CONTACT_ID_IDX;
import static com.android.server.people.prediction.linkage.TestDatabase.CEDGE_FIELD_ID_IDX;
import static com.android.server.people.prediction.linkage.TestDatabase.SEDGE_SHORTCUT_ID_IDX;
import static com.android.server.people.prediction.linkage.TestDatabase.SEDGE_FIELD_ID_IDX;
import static com.android.server.people.prediction.utils.CursorUtils.getIntOrNull;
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
import com.android.server.people.prediction.linkage.EntityEdgeContract.ShortcutEdge;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@EnableFlags(Flags.FLAG_ENABLE_PWM_SERVICE)
@RunWith(AndroidJUnit4.class)
public final class EntityEdgeContractTest {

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

    @Test
    public void testContactEdgeSchema() {
        int contactId = 101;
        String email = "email1@test.com";

        // Verify table creation
        testDb.get().execSQL(ContactEdge.SQL_CREATE_TABLE);
        for (String indexSql : ContactEdge.SQL_CREATE_INDICES) {
            testDb.get().execSQL(indexSql);
        }
        assertThat(testDb.hasTable(CONTACT_EDGE_TABLE)).isTrue();
        assertThat(testDb.hasIndex(CONTACT_EDGE_TABLE, CEDGE_CONTACT_ID_IDX)).isTrue();
        assertThat(testDb.hasIndex(CONTACT_EDGE_TABLE, CEDGE_FIELD_ID_IDX)).isTrue();

        // Verify insertion
        ContentValues values = new ContentValues();
        values.put(ContactEdge.CONTACT_ID, contactId);
        values.put(ContactEdge.FIELD_TYPE, EntityId.TYPE_EMAIL_ADDRESS);
        values.put(ContactEdge.FIELD_ID, email);
        long rowId = testDb.get().insert(CONTACT_EDGE_TABLE, null, values);

        // Verify querying
        try (Cursor cursor = testDb.queryAll(CONTACT_EDGE_TABLE)) {
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(getIntOrNull(cursor, ContactEdge._ID)).isEqualTo(rowId);
            assertThat(getIntOrNull(cursor, ContactEdge.CONTACT_ID)).isEqualTo(contactId);
            assertThat(getIntOrNull(cursor, ContactEdge.FIELD_TYPE))
                    .isEqualTo(EntityId.TYPE_EMAIL_ADDRESS);
            assertThat(getStringOrNull(cursor, ContactEdge.FIELD_ID)).isEqualTo(email);
        }

        // Verify table dropping
        testDb.get().execSQL(ContactEdge.SQL_DROP_TABLE);
        assertThat(testDb.hasTable(CONTACT_EDGE_TABLE)).isFalse();
        assertThat(testDb.hasIndex(CONTACT_EDGE_TABLE, CEDGE_CONTACT_ID_IDX)).isFalse();
        assertThat(testDb.hasIndex(CONTACT_EDGE_TABLE, CEDGE_FIELD_ID_IDX)).isFalse();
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
        testDb.get().insert(CONTACT_EDGE_TABLE, null, values1);
        testDb.get().insert(CONTACT_EDGE_TABLE, null, values2);
        testDb.get().insert(CONTACT_EDGE_TABLE, null, values3);

        try (Cursor cursor = testDb.queryAll(CONTACT_EDGE_TABLE)) {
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
        assertThat(testDb.hasTable(SHORTCUT_EDGE_TABLE)).isTrue();
        assertThat(testDb.hasIndex(SHORTCUT_EDGE_TABLE, SEDGE_SHORTCUT_ID_IDX)).isTrue();
        assertThat(testDb.hasIndex(SHORTCUT_EDGE_TABLE, SEDGE_FIELD_ID_IDX)).isTrue();

        // Verify insertion
        ContentValues values = new ContentValues();
        values.put(ShortcutEdge.APP_PACKAGE_ID, appPackageId);
        values.put(ShortcutEdge.SHORTCUT_ID, shortcutId);
        values.put(ShortcutEdge.FIELD_ID, email);
        long rowId = testDb.get().insert(SHORTCUT_EDGE_TABLE, null, values);

        // Verify querying
        try (Cursor cursor = testDb.queryAll(SHORTCUT_EDGE_TABLE)) {
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(getIntOrNull(cursor, ShortcutEdge._ID)).isEqualTo(rowId);
            assertThat(getIntOrNull(cursor, ShortcutEdge.APP_PACKAGE_ID)).isEqualTo(appPackageId);
            assertThat(getStringOrNull(cursor, ShortcutEdge.SHORTCUT_ID)).isEqualTo(shortcutId);
            assertThat(getStringOrNull(cursor, ShortcutEdge.FIELD_ID)).isEqualTo(email);
        }

        // Verify table dropping
        testDb.get().execSQL(ShortcutEdge.SQL_DROP_TABLE);
        assertThat(testDb.hasTable(SHORTCUT_EDGE_TABLE)).isFalse();
        assertThat(testDb.hasIndex(SHORTCUT_EDGE_TABLE, SEDGE_SHORTCUT_ID_IDX)).isFalse();
        assertThat(testDb.hasIndex(SHORTCUT_EDGE_TABLE, SEDGE_FIELD_ID_IDX)).isFalse();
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
        testDb.get().insert(SHORTCUT_EDGE_TABLE, null, values1);
        testDb.get().insert(SHORTCUT_EDGE_TABLE, null, values2);
        testDb.get().insert(SHORTCUT_EDGE_TABLE, null, values3);

        try (Cursor cursor = testDb.queryAll(SHORTCUT_EDGE_TABLE)) {
            assertThat(cursor.getCount()).isEqualTo(0);
        }
    }

    @Test
    public void testAppPackageSchema() {
        String appPackageName = "com.android.test.app";

        // Verify table creation
        testDb.get().execSQL(AppPackage.SQL_CREATE_TABLE);
        assertThat(testDb.hasTable(APP_PACKAGE_TABLE)).isTrue();

        // Verify insertion
        ContentValues values = new ContentValues();
        values.put(AppPackage.NAME, appPackageName);
        long rowId = testDb.get().insert(APP_PACKAGE_TABLE, null, values);

        // Verify querying
        try (Cursor cursor = testDb.queryAll(APP_PACKAGE_TABLE)) {
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(getIntOrNull(cursor, AppPackage._ID)).isEqualTo(rowId);
            assertThat(getStringOrNull(cursor, AppPackage.NAME)).isEqualTo(appPackageName);
        }

        // Verify table dropping
        testDb.get().execSQL(AppPackage.SQL_DROP_TABLE);
        assertThat(testDb.hasTable(APP_PACKAGE_TABLE)).isFalse();
    }

    @Test
    public void testAppPackageSchema_rowsWithNullValuesIgnored() {
        testDb.get().execSQL(AppPackage.SQL_CREATE_TABLE);

        // App package name is null.
        ContentValues values = new ContentValues();
        values.put(AppPackage.NAME, (String) null);
        testDb.get().insert(APP_PACKAGE_TABLE, null, values);

        try (Cursor cursor = testDb.queryAll(APP_PACKAGE_TABLE)) {
            assertThat(cursor.getCount()).isEqualTo(0);
        }
    }

    @Test
    public void testAppPackageSchema_duplicateIgnored() {
        String appPackageName = "com.android.test.app";

        testDb.get().execSQL(AppPackage.SQL_CREATE_TABLE);
        ContentValues values = new ContentValues();
        values.put(AppPackage.NAME, appPackageName);
        long rowId = testDb.get().insert(APP_PACKAGE_TABLE, null, values);
        // Insert again.
        testDb.get().insert(APP_PACKAGE_TABLE, null, values);

        try (Cursor cursor = testDb.queryAll(APP_PACKAGE_TABLE)) {
            assertThat(cursor.getCount()).isEqualTo(1);
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(getIntOrNull(cursor, AppPackage._ID)).isEqualTo(rowId);
            assertThat(getStringOrNull(cursor, AppPackage.NAME)).isEqualTo(appPackageName);
        }
    }
}
