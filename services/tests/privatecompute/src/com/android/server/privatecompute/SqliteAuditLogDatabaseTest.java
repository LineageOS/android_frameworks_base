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

package com.android.server.privatecompute;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.PersistableBundle;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.runner.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class SqliteAuditLogDatabaseTest {

    @Rule public TemporaryFolder mTempFolder = new TemporaryFolder();

    private Context mContext;
    private File mFolder;
    private SqliteAuditLogDatabase mDatabase;

    @Before
    public void setUp() throws Exception {
        mContext = ApplicationProvider.getApplicationContext();
        mFolder = mTempFolder.newFolder("audit_db_test");
        mDatabase = new SqliteAuditLogDatabase(mContext, mFolder, 1024 * 1024 /* 1 MB */);
    }

    @After
    public void tearDown() {
        if (mDatabase != null) {
            mDatabase.close();
        }
    }

    @Test
    public void testWriteAndRead() throws Exception {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putString("testKey", "testVal");
        byte[] payload;
        try (ByteArrayOutputStream stream = new ByteArrayOutputStream()) {
            bundle.writeToStream(stream);
            payload = stream.toByteArray();
        }
        mDatabase.write(1000L, 2000L, 123, "com.test.pkg", bundle, payload);

        List<AuditLogEntry> entries = mDatabase.read();
        assertThat(entries).hasSize(1);
        AuditLogEntry entry = entries.get(0);
        assertThat(entry.mRealTimeNanos).isEqualTo(1000L);
        assertThat(entry.mCurrentTimeMillis).isEqualTo(2000L);
        assertThat(entry.mCallingUid).isEqualTo(123);
        assertThat(entry.mCallingPackage).isEqualTo("com.test.pkg");
        assertThat(entry.getBundle().getString("testKey")).isEqualTo("testVal");
    }

    @Test
    public void testWrite_populatesNewSchemaColumns() throws Exception {
        PersistableBundle bundle = new PersistableBundle();
        /* @AuditFeature */ int testFeature = 1; // e.g., FEATURE_PROACTIVE_ASSISTANCE
        /* @EntryType */ int testEntryType = 3; // e.g., ENTRY_TYPE_PROACTIVE_ASSISTANCE
        bundle.putInt("feature", testFeature);
        bundle.putInt("entry_type", testEntryType);
        bundle.putBoolean("is_limited_data", true);
        bundle.putString("trigger", "test_trigger");
        bundle.putString("destination_packagename", "test_dest");
        bundle.putInt("destination_uid", 456);
        bundle.putString("egressed_query", "test_query");
        bundle.putString("response", "test_response");

        byte[] payload;
        try (ByteArrayOutputStream stream = new ByteArrayOutputStream()) {
            bundle.writeToStream(stream);
            payload = stream.toByteArray();
        }
        mDatabase.write(1000L, 2000L, 123, "com.test.pkg", bundle, payload);

        try (SQLiteDatabase db =
                        SQLiteDatabase.openDatabase(
                                new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(),
                                null,
                                SQLiteDatabase.OPEN_READONLY);
                Cursor cursor =
                        db.query(
                                SqliteAuditLogSchema.TABLE_NAME,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null)) {
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(
                            cursor.getInt(
                                    cursor.getColumnIndexOrThrow(
                                            SqliteAuditLogSchema.COLUMN_FEATURE)))
                    .isEqualTo(testFeature);
            assertThat(
                            cursor.getInt(
                                    cursor.getColumnIndexOrThrow(
                                            SqliteAuditLogSchema.COLUMN_ENTRY_TYPE)))
                    .isEqualTo(testEntryType);
            assertThat(
                            cursor.getInt(
                                    cursor.getColumnIndexOrThrow(
                                            SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA)))
                    .isEqualTo(1);
            assertThat(
                            cursor.getString(
                                    cursor.getColumnIndexOrThrow(
                                            SqliteAuditLogSchema.COLUMN_TRIGGER)))
                    .isEqualTo("test_trigger");
            assertThat(
                            cursor.getString(
                                    cursor.getColumnIndexOrThrow(
                                            SqliteAuditLogSchema.COLUMN_DESTINATION_PACKAGENAME)))
                    .isEqualTo("test_dest");
            assertThat(
                            cursor.getInt(
                                    cursor.getColumnIndexOrThrow(
                                            SqliteAuditLogSchema.COLUMN_DESTINATION_UID)))
                    .isEqualTo(456);
            assertThat(
                            cursor.getString(
                                    cursor.getColumnIndexOrThrow(
                                            SqliteAuditLogSchema.COLUMN_EGRESSED_QUERY)))
                    .isEqualTo("test_query");
            assertThat(
                            cursor.getString(
                                    cursor.getColumnIndexOrThrow(
                                            SqliteAuditLogSchema.COLUMN_RESPONSE)))
                    .isEqualTo("test_response");
        }
    }

    @Test
    public void testWriteAndRead_withGatewayPackageName() throws Exception {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putString("testKey", "testVal");
        byte[] payload;
        try (ByteArrayOutputStream stream = new ByteArrayOutputStream()) {
            bundle.writeToStream(stream);
            payload = stream.toByteArray();
        }
        String gatewayPackage = "com.test.gateway";
        mDatabase.write(1000L, 2000L, 123, "com.test.pkg", bundle, payload, gatewayPackage);

        List<AuditLogEntry> entries = mDatabase.read();
        assertThat(entries).hasSize(1);
        AuditLogEntry entry = entries.get(0);
        assertThat(entry.mCallingPackage).isEqualTo("com.test.pkg");

        try (SQLiteDatabase db =
                        SQLiteDatabase.openDatabase(
                                new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(),
                                null,
                                SQLiteDatabase.OPEN_READONLY);
                Cursor cursor =
                        db.query(
                                SqliteAuditLogSchema.TABLE_NAME,
                                null,
                                null,
                                null,
                                null,
                                null,
                                null)) {
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(
                            cursor.getString(
                                    cursor.getColumnIndexOrThrow(
                                            SqliteAuditLogSchema.COLUMN_GATEWAY_PACKAGE_NAME)))
                    .isEqualTo(gatewayPackage);
        }
    }
}
