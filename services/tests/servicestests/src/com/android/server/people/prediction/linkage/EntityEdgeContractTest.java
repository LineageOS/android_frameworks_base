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

import static com.android.server.people.prediction.utils.CursorUtils.getIntOrNull;
import static com.android.server.people.prediction.utils.CursorUtils.getStringOrNull;
import static com.google.common.truth.Truth.assertThat;

import android.app.people.EntityId;
import android.app.people.flags.Flags;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteException;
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

    private static final class TestDatabase {
        private final SQLiteDatabase mDb;

        TestDatabase() {
            mDb = SQLiteDatabase.create(/* factory= */ null);
        }

        SQLiteDatabase get() {
            return mDb;
        }

        Cursor queryAll(String tableName) {
            return mDb.query(
                    tableName,
                    /* columns= */ null,
                    /* selection= */ null,
                    /* selectionArgs= */ null,
                    /* groupBy= */ null,
                    /* having= */ null,
                    /* orderBy= */ null);
        }

        boolean hasTable(String tableName) {
            try (Cursor cursor = queryAll("sqlite_master")) {
                while (cursor.moveToNext()) {
                    if (!"table".equals(getStringOrNull(cursor, "type"))) {
                        continue;
                    }
                    if (tableName.equals(getStringOrNull(cursor, "name"))) {
                        return true;
                    }
                }
            }
            return false;
        }

        void close() {
            mDb.close();
        }
    }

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
        String tableName = "contact_edge";
        int contactId = 101;
        String email = "email1@test.com";

        // Verify table creation
        testDb.get().execSQL(ContactEdge.SQL_CREATE_TABLE);
        assertThat(testDb.hasTable(tableName)).isTrue();

        // Verify insertion
        ContentValues values = new ContentValues();
        values.put(ContactEdge.CONTACT_ID, contactId);
        values.put(ContactEdge.FIELD_TYPE, EntityId.TYPE_EMAIL_ADDRESS);
        values.put(ContactEdge.FIELD_ID, email);
        long rowId = testDb.get().insert(tableName, null, values);

        // Verify querying
        try (Cursor cursor = testDb.queryAll(tableName)) {
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(getIntOrNull(cursor, ContactEdge._ID)).isEqualTo(rowId);
            assertThat(getIntOrNull(cursor, ContactEdge.CONTACT_ID)).isEqualTo(contactId);
            assertThat(getIntOrNull(cursor, ContactEdge.FIELD_TYPE))
                    .isEqualTo(EntityId.TYPE_EMAIL_ADDRESS);
            assertThat(getStringOrNull(cursor, ContactEdge.FIELD_ID)).isEqualTo(email);
        }

        // Verify table dropping
        testDb.get().execSQL(ContactEdge.SQL_DROP_TABLE);
        assertThat(testDb.hasTable(tableName)).isFalse();
    }

    @Test
    public void testShortcutEdgeSchema() {
        String tableName = "shortcut_edge";
        int appPackageId = 42;
        String shortcutId = "shortcut_id_123";
        String email = "email1@test.com";

        // Verify table creation
        testDb.get().execSQL(ShortcutEdge.SQL_CREATE_TABLE);
        assertThat(testDb.hasTable(tableName)).isTrue();

        // Verify insertion
        ContentValues values = new ContentValues();
        values.put(ShortcutEdge.APP_PACKAGE_ID, appPackageId);
        values.put(ShortcutEdge.SHORTCUT_ID, shortcutId);
        values.put(ShortcutEdge.FIELD_ID, email);
        long rowId = testDb.get().insert(tableName, null, values);

        // Verify querying
        try (Cursor cursor = testDb.queryAll(tableName)) {
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(getIntOrNull(cursor, ShortcutEdge._ID)).isEqualTo(rowId);
            assertThat(getIntOrNull(cursor, ShortcutEdge.APP_PACKAGE_ID)).isEqualTo(appPackageId);
            assertThat(getStringOrNull(cursor, ShortcutEdge.SHORTCUT_ID)).isEqualTo(shortcutId);
            assertThat(getStringOrNull(cursor, ShortcutEdge.FIELD_ID)).isEqualTo(email);
        }

        // Verify table dropping
        testDb.get().execSQL(ShortcutEdge.SQL_DROP_TABLE);
        assertThat(testDb.hasTable(tableName)).isFalse();
    }

    @Test
    public void testAppPackageSchema() {
        String tableName = "app_package";
        String appPackageName = "com.android.test.app";

        // Verify table creation
        testDb.get().execSQL(AppPackage.SQL_CREATE_TABLE);
        assertThat(testDb.hasTable(tableName)).isTrue();

        // Verify insertion
        ContentValues values = new ContentValues();
        values.put(AppPackage.NAME, appPackageName);
        long rowId = testDb.get().insert(tableName, null, values);

        // Verify querying
        try (Cursor cursor = testDb.queryAll(tableName)) {
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(getIntOrNull(cursor, AppPackage._ID)).isEqualTo(rowId);
            assertThat(getStringOrNull(cursor, AppPackage.NAME)).isEqualTo(appPackageName);
        }

        // Verify table dropping
        testDb.get().execSQL(AppPackage.SQL_DROP_TABLE);
        assertThat(testDb.hasTable(tableName)).isFalse();
    }
}
