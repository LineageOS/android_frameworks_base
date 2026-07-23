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

import static org.junit.Assert.assertThrows;

import android.app.privatecompute.AuditLogDataEntry;
import android.app.privatecompute.AuditLogDataQuery;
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
        @AuditLogDataEntry.AuditFeature int testFeature = 1; // e.g., FEATURE_PROACTIVE_ASSISTANCE
        @AuditLogDataEntry.EntryType int testEntryType = 3; // e.g., ENTRY_TYPE_PROACTIVE_ASSISTANCE
        bundle.putInt(AuditLogBundleKeys.FEATURE, testFeature);
        bundle.putInt(AuditLogBundleKeys.ENTRY_TYPE, testEntryType);
        bundle.putBoolean("is_limited_data", true);
        bundle.putString(AuditLogBundleKeys.TRIGGER, "test_trigger");
        bundle.putString(AuditLogBundleKeys.EGRESS_PACKAGE_NAME, "test_dest");
        bundle.putInt(AuditLogBundleKeys.DESTINATION_UID, 456);
        bundle.putString(AuditLogBundleKeys.QUERY, "test_query");
        bundle.putString(AuditLogBundleKeys.RESPONSE, "test_response");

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
                                            SqliteAuditLogSchema.COLUMN_EGRESS_PACKAGE_NAME)))
                    .isEqualTo("test_dest");
            assertThat(
                            cursor.getInt(
                                    cursor.getColumnIndexOrThrow(
                                            SqliteAuditLogSchema.COLUMN_DESTINATION_UID)))
                    .isEqualTo(456);
            assertThat(
                            cursor.getString(
                                    cursor.getColumnIndexOrThrow(
                                            SqliteAuditLogSchema.COLUMN_QUERY)))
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

    @Test
    public void testReadDataEntries_withFiltersAndPagination() throws Exception {
        PersistableBundle b1 = new PersistableBundle();
        b1.putInt(AuditLogBundleKeys.FEATURE, 1);
        b1.putInt(AuditLogBundleKeys.ENTRY_TYPE, 1);
        b1.putString(AuditLogBundleKeys.QUERY, "query1");
        byte[] p1 = serializeBundle(b1);
        mDatabase.write(1000L, 2000L, 111, "com.pkg1", b1, p1);

        PersistableBundle b2 = new PersistableBundle();
        b2.putInt(AuditLogBundleKeys.FEATURE, 1);
        b2.putInt(AuditLogBundleKeys.ENTRY_TYPE, 1);
        b2.putString(AuditLogBundleKeys.QUERY, "query2");
        byte[] p2 = serializeBundle(b2);
        mDatabase.write(1001L, 2001L, 222, "com.pkg2", b2, p2);

        PersistableBundle b3 = new PersistableBundle();
        b3.putInt(AuditLogBundleKeys.FEATURE, 2);
        b3.putInt(AuditLogBundleKeys.ENTRY_TYPE, 1);
        b3.putString(AuditLogBundleKeys.QUERY, "query3");
        byte[] p3 = serializeBundle(b3);
        mDatabase.write(1002L, 2002L, 111, "com.pkg1", b3, p3);

        PersistableBundle b4 = new PersistableBundle();
        b4.putInt(AuditLogBundleKeys.FEATURE, 1);
        b4.putInt(AuditLogBundleKeys.ENTRY_TYPE, 1);
        b4.putString(AuditLogBundleKeys.QUERY, "query4");
        byte[] p4 = serializeBundle(b4);
        mDatabase.write(1003L, 2003L, 111, "com.pkg1", b4, p4);

        AuditLogDataQuery q1 =
                new AuditLogDataQuery.Builder().setAuditedPackageName("com.pkg1").build();
        List<AuditLogDataEntry> r1 = mDatabase.readDataEntries(q1);
        assertThat(r1).hasSize(3);
        assertThat(r1.get(0).getAuditedPackageName()).isEqualTo("com.pkg1");
        assertThat(r1.get(0).getEgressedQuery()).isEqualTo("query1");
        assertThat(r1.get(1).getEgressedQuery()).isEqualTo("query3");
        assertThat(r1.get(2).getEgressedQuery()).isEqualTo("query4");

        AuditLogDataQuery q2 = new AuditLogDataQuery.Builder().setFeature(1).build();
        List<AuditLogDataEntry> r2 = mDatabase.readDataEntries(q2);
        assertThat(r2).hasSize(3);
        assertThat(r2.get(0).getEgressedQuery()).isEqualTo("query1");
        assertThat(r2.get(1).getEgressedQuery()).isEqualTo("query2");
        assertThat(r2.get(2).getEgressedQuery()).isEqualTo("query4");

        AuditLogDataQuery q3 =
                new AuditLogDataQuery.Builder()
                        .setAuditedPackageName("com.pkg1")
                        .setFeature(1)
                        .build();
        List<AuditLogDataEntry> r3 = mDatabase.readDataEntries(q3);
        assertThat(r3).hasSize(2);
        assertThat(r3.get(0).getEgressedQuery()).isEqualTo("query1");
        assertThat(r3.get(1).getEgressedQuery()).isEqualTo("query4");

        AuditLogDataQuery q4 =
                new AuditLogDataQuery.Builder()
                        .setAuditedPackageName("com.pkg1")
                        .setMaxNumberOfEntries(2)
                        .build();
        List<AuditLogDataEntry> r4 = mDatabase.readDataEntries(q4);
        assertThat(r4).hasSize(2);
        assertThat(r4.get(0).getEgressedQuery()).isEqualTo("query1");
        assertThat(r4.get(1).getEgressedQuery()).isEqualTo("query3");

        String token = r4.get(1).getPaginationToken();
        assertThat(token).isNotNull();

        AuditLogDataQuery q5 =
                new AuditLogDataQuery.Builder()
                        .setAuditedPackageName("com.pkg1")
                        .setPaginationToken(token)
                        .setMaxNumberOfEntries(2)
                        .build();
        List<AuditLogDataEntry> r5 = mDatabase.readDataEntries(q5);
        assertThat(r5).hasSize(1);
        assertThat(r5.get(0).getEgressedQuery()).isEqualTo("query4");
    }

    @Test
    public void testReadDataEntries_invalidPaginationToken_throwsException() {
        AuditLogDataQuery query =
                new AuditLogDataQuery.Builder().setPaginationToken("invalid_token").build();
        assertThrows(IllegalArgumentException.class, () -> mDatabase.readDataEntries(query));
    }

    private byte[] serializeBundle(PersistableBundle bundle) throws Exception {
        try (ByteArrayOutputStream stream = new ByteArrayOutputStream()) {
            bundle.writeToStream(stream);
            return stream.toByteArray();
        }
    }

    @Test
    public void testGetLastEntryTimestamp() throws Exception {
        assertThat(mDatabase.getLastEntryTimestamp()).isEqualTo(0L);

        PersistableBundle bundle1 = new PersistableBundle();
        mDatabase.write(1000L, 2000L, 123, "com.test.pkg", bundle1, new byte[0]);
        assertThat(mDatabase.getLastEntryTimestamp()).isEqualTo(2000L);

        PersistableBundle bundle2 = new PersistableBundle();
        mDatabase.write(3000L, 4000L, 123, "com.test.pkg", bundle2, new byte[0]);
        assertThat(mDatabase.getLastEntryTimestamp()).isEqualTo(4000L);
    }

    @Test
    public void testGetDatabaseFileSize() throws Exception {
        // File doesn't exist yet
        assertThat(mDatabase.getDatabaseFileSize()).isEqualTo(0L);

        PersistableBundle bundle = new PersistableBundle();
        mDatabase.write(1000L, 2000L, 123, "com.test.pkg", bundle, new byte[0]);

        long size = mDatabase.getDatabaseFileSize();
        assertThat(size).isGreaterThan(0L);
    }
}
