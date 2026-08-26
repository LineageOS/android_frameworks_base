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
import android.os.Process;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.runner.AndroidJUnit4;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.StringWriter;
import java.util.List;
import java.util.concurrent.TimeUnit;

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
        long now = System.currentTimeMillis();
        PersistableBundle bundle = new PersistableBundle();
        bundle.putString("testKey", "testVal");

        mDatabase.write(1000L, now, 123, "com.test.pkg", bundle);

        List<AuditLogEntry> entries = mDatabase.read();
        assertThat(entries).hasSize(1);
        AuditLogEntry entry = entries.get(0);
        assertThat(entry.mRealTimeNanos).isEqualTo(1000L);
        assertThat(entry.mCurrentTimeMillis).isEqualTo(now);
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

        mDatabase.write(1000L, System.currentTimeMillis(), 123, "com.test.pkg", bundle);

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
        String gatewayPackage = "com.test.gateway";
        mDatabase.write(
                1000L,
                System.currentTimeMillis(),
                123,
                "com.test.pkg",
                bundle,
                gatewayPackage);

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
        long now = System.currentTimeMillis();
        PersistableBundle b1 = new PersistableBundle();
        b1.putInt(AuditLogBundleKeys.FEATURE, 1);
        b1.putInt(AuditLogBundleKeys.ENTRY_TYPE, 1);
        b1.putString(AuditLogBundleKeys.QUERY, "query1");
        mDatabase.write(1000L, now, 111, "com.pkg1", b1);

        PersistableBundle b2 = new PersistableBundle();
        b2.putInt(AuditLogBundleKeys.FEATURE, 1);
        b2.putInt(AuditLogBundleKeys.ENTRY_TYPE, 1);
        b2.putString(AuditLogBundleKeys.QUERY, "query2");
        mDatabase.write(1001L, now + 1, 222, "com.pkg2", b2);

        PersistableBundle b3 = new PersistableBundle();
        b3.putInt(AuditLogBundleKeys.FEATURE, 2);
        b3.putInt(AuditLogBundleKeys.ENTRY_TYPE, 1);
        b3.putString(AuditLogBundleKeys.QUERY, "query3");
        mDatabase.write(1002L, now + 2, 111, "com.pkg1", b3);

        PersistableBundle b4 = new PersistableBundle();
        b4.putInt(AuditLogBundleKeys.FEATURE, 1);
        b4.putInt(AuditLogBundleKeys.ENTRY_TYPE, 1);
        b4.putString(AuditLogBundleKeys.QUERY, "query4");
        mDatabase.write(1003L, now + 3, 111, "com.pkg1", b4);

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

    @Test
    public void testReadDataEntries_invalidPaginationToken_withDatabase_throwsException()
            throws Exception {
        PersistableBundle bundle = new PersistableBundle();
        mDatabase.write(1000L, 2000L, 123, "com.test.pkg", bundle);

        AuditLogDataQuery query =
                new AuditLogDataQuery.Builder().setPaginationToken("invalid_token").build();
        assertThrows(IllegalArgumentException.class, () -> mDatabase.readDataEntries(query));
    }

    @Test
    public void testReadDataEntries_validPaginationToken_noDatabase_returnsEmpty() {
        AuditLogDataQuery query =
                new AuditLogDataQuery.Builder().setPaginationToken("12345").build();
        List<AuditLogDataEntry> entries = mDatabase.readDataEntries(query);
        assertThat(entries).isEmpty();
    }

    @Test
    public void testReadDataEntries_populatesGatewayPackageName() throws Exception {
        long now = System.currentTimeMillis();
        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt(AuditLogBundleKeys.FEATURE, 1);
        bundle.putInt(AuditLogBundleKeys.ENTRY_TYPE, 1);
        String gatewayPackage = "com.test.gateway";

        mDatabase.write(1000L, now, 123, "com.test.pkg", bundle, gatewayPackage);

        AuditLogDataQuery query =
                new AuditLogDataQuery.Builder().setAuditedPackageName("com.test.pkg").build();
        List<AuditLogDataEntry> entries = mDatabase.readDataEntries(query);
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).getGatewayPackageName()).isEqualTo(gatewayPackage);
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
        mDatabase.write(1000L, 2000L, 123, "com.test.pkg", bundle1);
        assertThat(mDatabase.getLastEntryTimestamp()).isEqualTo(2000L);

        PersistableBundle bundle2 = new PersistableBundle();
        mDatabase.write(3000L, 4000L, 123, "com.test.pkg", bundle2);
        assertThat(mDatabase.getLastEntryTimestamp()).isEqualTo(4000L);
    }

    @Test
    public void testGetDatabaseFileSize() throws Exception {
        // File doesn't exist yet
        assertThat(mDatabase.getDatabaseFileSize()).isEqualTo(0L);

        PersistableBundle bundle = new PersistableBundle();
        mDatabase.write(1000L, System.currentTimeMillis(), 123, "com.test.pkg", bundle);

        long size = mDatabase.getDatabaseFileSize();
        assertThat(size).isGreaterThan(0L);
    }

    /**
     * Verifies that {@link SqliteAuditLogDatabase#getLogicalSizeBytes()} returns 0 when the
     * database file does not exist yet, and returns a non-zero logical size after entries are
     * written.
     */
    @Test
    public void testGetLogicalSizeBytes() throws Exception {
        // Scenario 1: Database file does not exist yet; logical size should be 0.
        assertThat(mDatabase.getLogicalSizeBytes()).isEqualTo(0L);

        // Write an entry to initialize the database and insert data.
        PersistableBundle bundle = new PersistableBundle();
        mDatabase.write(1000L, 2000L, 123, "com.test.pkg", bundle);

        // Scenario 2: Database exists and contains data; logical size should be greater than 0.
        long logicalSize = mDatabase.getLogicalSizeBytes();
        assertThat(logicalSize).isGreaterThan(0L);
    }

    @Test
    public void testTrim_callsDeleteObsoleteDataFirst_andEarlyExits() throws Exception {
        SqliteAuditLogDatabase smallDatabase =
                new SqliteAuditLogDatabase(mContext, mFolder, 30 * 1024);
        try {
            long now = System.currentTimeMillis();

            // Write 1: Expired LIMITED entry (73h retention expired) with 35 KB payload.
            PersistableBundle b1 = new PersistableBundle();
            b1.putBoolean("is_limited_data", true); // 72h retention
            b1.putString("large", "x".repeat(35 * 1024));
            smallDatabase.write(
                    1000L,
                    now - TimeUnit.HOURS.toMillis(73),
                    123,
                    "com.test",
                    b1);

            // Write 2: Active entry with 5 KB payload.
            PersistableBundle b2 = new PersistableBundle();
            b2.putBoolean("is_limited_data", false); // 12h retention (active)
            smallDatabase.write(
                    2000L,
                    now - TimeUnit.HOURS.toMillis(1),
                    123,
                    "com.test",
                    b2);

            // Verify: Write 1 is deleted, Write 2 is present.
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                         new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(), null,
                         SQLiteDatabase.OPEN_READONLY);
                    Cursor cursor = db.query(SqliteAuditLogSchema.TABLE_NAME,
                            new String[] {SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS}, null,
                            null, null, null, null)) {
                assertThat(cursor.getCount()).isEqualTo(1);
                assertThat(cursor.moveToFirst()).isTrue();
                assertThat(cursor.getLong(0)).isEqualTo(2000L); // Only Write 2 remains
            }
        } finally {
            smallDatabase.close();
        }
    }

    @Test
    public void testTrim_evictsOldestWhenDeleteObsoleteDataIsNotEnough() throws Exception {
        SqliteAuditLogDatabase smallDatabase =
                new SqliteAuditLogDatabase(mContext, mFolder, 30 * 1024);
        try {
            long now = System.currentTimeMillis();

            // Write 1: Active entry with 35 KB payload.
            PersistableBundle b1 = new PersistableBundle();
            b1.putBoolean("is_limited_data", false); // 12h retention (active)
            b1.putString("large", "x".repeat(35 * 1024));
            smallDatabase.write(
                    1000L,
                    now - TimeUnit.HOURS.toMillis(1),
                    123,
                    "com.test",
                    b1);

            // Write 2: Active entry with 5 KB payload.
            PersistableBundle b2 = new PersistableBundle();
            b2.putBoolean("is_limited_data", false);
            smallDatabase.write(
                    2000L,
                    now - TimeUnit.HOURS.toMillis(1),
                    123,
                    "com.test",
                    b2);

            // Verify: Write 1 is evicted, Write 2 is present.
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                         new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(), null,
                         SQLiteDatabase.OPEN_READONLY);
                    Cursor cursor = db.query(SqliteAuditLogSchema.TABLE_NAME,
                            new String[] {SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS}, null,
                            null, null, null, null)) {
                assertThat(cursor.getCount()).isEqualTo(1);
                assertThat(cursor.moveToFirst()).isTrue();
                assertThat(cursor.getLong(0)).isEqualTo(2000L); // Only Write 2 remains
            }
        } finally {
            smallDatabase.close();
        }
    }

    @Test
    public void testDeleteObsoleteData_purgesObsoleteDataAcrossBothRetentionPeriods()
            throws Exception {
        long now = System.currentTimeMillis();

        // Expired FULL mode entry (13h old > 12h retention)
        PersistableBundle b1 = new PersistableBundle();
        b1.putBoolean("is_limited_data", false);
        mDatabase.write(
                1000L,
                now - TimeUnit.HOURS.toMillis(13),
                123,
                "com.test",
                b1);

        // Active FULL mode entry (11h old < 12h retention)
        PersistableBundle b2 = new PersistableBundle();
        b2.putBoolean("is_limited_data", false);
        mDatabase.write(
                2000L,
                now - TimeUnit.HOURS.toMillis(11),
                123,
                "com.test",
                b2);

        // Expired LIMITED mode entry (73h old > 72h retention)
        PersistableBundle b3 = new PersistableBundle();
        b3.putBoolean("is_limited_data", true);
        mDatabase.write(
                3000L,
                now - TimeUnit.HOURS.toMillis(73),
                123,
                "com.test",
                b3);

        // Active LIMITED mode entry (71h old < 72h retention)
        PersistableBundle b4 = new PersistableBundle();
        b4.putBoolean("is_limited_data", true);
        mDatabase.write(
                4000L,
                now - TimeUnit.HOURS.toMillis(71),
                123,
                "com.test",
                b4);

        // Invoke deletion directly via open writable DB connection
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                     new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(), null,
                     SQLiteDatabase.OPEN_READWRITE)) {
            mDatabase.deleteObsoleteData(db);
        }

        // Verify: Expired entries (1000L and 3000L) are deleted; active entries (2000L, 4000L)
        // remain.
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                     new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(), null,
                     SQLiteDatabase.OPEN_READONLY);
                Cursor cursor = db.query(SqliteAuditLogSchema.TABLE_NAME,
                        new String[] {SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS}, null,
                        null, null, null,
                        SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS + " ASC")) {
            assertThat(cursor.getCount()).isEqualTo(2);
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(cursor.getLong(0)).isEqualTo(2000L);
            assertThat(cursor.moveToNext()).isTrue();
            assertThat(cursor.getLong(0)).isEqualTo(4000L);
        }
    }

    @Test
    public void testDeleteObsoleteData_nonObsoleteDataRemains() throws Exception {
        long now = System.currentTimeMillis();

        // Active FULL mode entry (1h old)
        PersistableBundle b1 = new PersistableBundle();
        b1.putBoolean("is_limited_data", false);
        mDatabase.write(
                1000L,
                now - TimeUnit.HOURS.toMillis(1),
                123,
                "com.test",
                b1);

        // Active LIMITED mode entry (10h old)
        PersistableBundle b2 = new PersistableBundle();
        b2.putBoolean("is_limited_data", true);
        mDatabase.write(
                2000L,
                now - TimeUnit.HOURS.toMillis(10),
                123,
                "com.test",
                b2);

        // Invoke deletion directly via open writable DB connection
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                     new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(), null,
                     SQLiteDatabase.OPEN_READWRITE)) {
            mDatabase.deleteObsoleteData(db);
        }

        // Verify both non-obsolete entries remain
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(
                     new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(), null,
                     SQLiteDatabase.OPEN_READONLY);
                Cursor cursor = db.query(SqliteAuditLogSchema.TABLE_NAME,
                        new String[] {SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS}, null,
                        null, null, null,
                        SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS + " ASC")) {
            assertThat(cursor.getCount()).isEqualTo(2);
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(cursor.getLong(0)).isEqualTo(1000L);
            assertThat(cursor.moveToNext()).isTrue();
            assertThat(cursor.getLong(0)).isEqualTo(2000L);
        }
    }

    @Test
    public void testTrim_capacityExceededTriggersObsoletePurgeAndEviction() throws Exception {
        // Create database with an 80 KB limit
        SqliteAuditLogDatabase smallDatabase =
                new SqliteAuditLogDatabase(mContext, mFolder, 80 * 1024);
        try {
            long now = System.currentTimeMillis();
            String largeData = "x".repeat(10 * 1024); // 10 KB payload string

            // Expired FULL mode entry (13h old > 12h retention) with large payload
            PersistableBundle bExpired = new PersistableBundle();
            bExpired.putBoolean("is_limited_data", false);
            bExpired.putString("large", largeData);
            smallDatabase.write(
                    1000L,
                    now - TimeUnit.HOURS.toMillis(13),
                    123,
                    "com.test",
                    bExpired);

            // Active FULL mode entries with large payloads
            PersistableBundle bActive1 = new PersistableBundle();
            bActive1.putBoolean("is_limited_data", false);
            bActive1.putString("large", largeData);
            smallDatabase.write(
                    2000L,
                    now - TimeUnit.HOURS.toMillis(1),
                    123,
                    "com.test",
                    bActive1);

            PersistableBundle bActive2 = new PersistableBundle();
            bActive2.putBoolean("is_limited_data", false);
            bActive2.putString("large", largeData);
            smallDatabase.write(
                    2500L,
                    now - TimeUnit.HOURS.toMillis(1),
                    123,
                    "com.test",
                    bActive2);

            smallDatabase.write(
                    3000L,
                    now - TimeUnit.HOURS.toMillis(1),
                    123,
                    "com.test",
                    bActive2);

            smallDatabase.write(4000L, now, 123, "com.test", bActive2);
            smallDatabase.write(5000L, now, 123, "com.test", bActive2);

            // Exceed capacity and trigger check
            smallDatabase.write(6000L, now, 123, "com.test", bActive2);

            // Verify obsolete entry (1000L) was purged AND oldest active entry (2000L) was
            // FIFO evicted
            try (SQLiteDatabase db =
                    SQLiteDatabase.openDatabase(
                            new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(),
                            null,
                            SQLiteDatabase.OPEN_READONLY);
                    Cursor cursor =
                            db.query(
                                    SqliteAuditLogSchema.TABLE_NAME,
                                    new String[] {
                                        SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS
                                    },
                                    null,
                                    null,
                                    null,
                                    null,
                                    SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS + " ASC")) {
                assertThat(cursor.getCount()).isEqualTo(5);
                assertThat(cursor.moveToFirst()).isTrue();
                assertThat(cursor.getLong(0)).isEqualTo(2500L);
                assertThat(cursor.moveToNext()).isTrue();
                assertThat(cursor.getLong(0)).isEqualTo(3000L);
                assertThat(cursor.moveToNext()).isTrue();
                assertThat(cursor.getLong(0)).isEqualTo(4000L);
                assertThat(cursor.moveToNext()).isTrue();
                assertThat(cursor.getLong(0)).isEqualTo(5000L);
                assertThat(cursor.moveToNext()).isTrue();
                assertThat(cursor.getLong(0)).isEqualTo(6000L);
            }
        } finally {
            smallDatabase.close();
        }
    }

    @Test
    public void testWrite_resolvesDestinationPackageNameFromDestinationUid() throws Exception {
        long now = System.currentTimeMillis();
        PersistableBundle bundle = new PersistableBundle();
        bundle.putInt("destination_uid", 1000);

        mDatabase.write(1000L, now, 123, "com.test.pkg", bundle);

        AuditLogDataQuery query =
                new AuditLogDataQuery.Builder().setAuditedPackageName("com.test.pkg").build();
        List<AuditLogDataEntry> entries = mDatabase.readDataEntries(query);
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).getEgressPackageName()).isEqualTo("android.uid.system:1000");
    }

    @Test
    public void testClearAndVacuum_vacuumsDatabase() throws Exception {
        SqliteAuditLogDatabase database =
                new SqliteAuditLogDatabase(mContext, mFolder, 100 * 1024);
        try {
            long now = System.currentTimeMillis();

            // Entries with 40 KB payloads
            PersistableBundle bExpired = new PersistableBundle();
            bExpired.putBoolean("is_limited_data", false);
            bExpired.putString("large", "x".repeat(40 * 1024));
            database.write(1000L, now, 123, "com.test", bExpired);
            database.write(2000L, now, 123, "com.test", bExpired);

            File walFile = new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME + "-wal");
            long sizeBeforeClear =
                    database.getDatabaseFileSize() + (walFile.exists() ? walFile.length() : 0);
            assertThat(sizeBeforeClear).isGreaterThan(50 * 1024L);

            // Clear and vacuum database
            database.clear();

            long sizeAfterClear = database.getDatabaseFileSize();

            // Verify VACUUM reduced the physical database file size on disk
            assertThat(sizeAfterClear).isLessThan(sizeBeforeClear);
        } finally {
            database.close();
        }
    }

    @Test
    public void testRetention_filtersExpiredRows() throws Exception {
        long now = System.currentTimeMillis();

        // 1. Not limited (ALL / FULL mode) - 12h retention
        PersistableBundle bAllExpired = new PersistableBundle();
        bAllExpired.putBoolean("is_limited_data", false);
        mDatabase.write(
                1000L,
                now - SqliteAuditLogDatabase.RETENTION_MODE_ALL_MILLIS - TimeUnit.HOURS.toMillis(1),
                123,
                "com.test",
                bAllExpired);

        PersistableBundle bAllActive = new PersistableBundle();
        bAllActive.putBoolean("is_limited_data", false);
        mDatabase.write(
                2000L,
                now - SqliteAuditLogDatabase.RETENTION_MODE_ALL_MILLIS + TimeUnit.HOURS.toMillis(1),
                123,
                "com.test",
                bAllActive);

        // 2. Limited (LIMITED mode) - 72h retention
        PersistableBundle bLimitedExpired = new PersistableBundle();
        bLimitedExpired.putBoolean("is_limited_data", true);
        mDatabase.write(
                3000L,
                now
                        - SqliteAuditLogDatabase.RETENTION_MODE_LIMITED_MILLIS
                        - TimeUnit.HOURS.toMillis(1),
                123,
                "com.test",
                bLimitedExpired);

        PersistableBundle bLimitedActive = new PersistableBundle();
        bLimitedActive.putBoolean("is_limited_data", true);
        mDatabase.write(
                4000L,
                now
                        - SqliteAuditLogDatabase.RETENTION_MODE_LIMITED_MILLIS
                        + TimeUnit.HOURS.toMillis(1),
                123,
                "com.test",
                bLimitedActive);

        // Read all
        List<AuditLogEntry> entries = mDatabase.read();
        assertThat(entries).hasSize(2);
        assertThat(entries.get(0).mRealTimeNanos).isEqualTo(2000L);
        assertThat(entries.get(1).mRealTimeNanos).isEqualTo(4000L);

        // Read data entries
        AuditLogDataQuery query = new AuditLogDataQuery.Builder().build();
        List<AuditLogDataEntry> dataEntries = mDatabase.readDataEntries(query);
        assertThat(dataEntries).hasSize(2);
        assertThat(dataEntries.get(0).getAuditTimestampMillis())
                .isEqualTo(
                        now
                                - SqliteAuditLogDatabase.RETENTION_MODE_ALL_MILLIS
                                + TimeUnit.HOURS.toMillis(1));
        assertThat(dataEntries.get(1).getAuditTimestampMillis())
                .isEqualTo(
                        now
                                - SqliteAuditLogDatabase.RETENTION_MODE_LIMITED_MILLIS
                                + TimeUnit.HOURS.toMillis(1));

        // Export to JSON
        StringWriter writer = new StringWriter();
        mDatabase.exportToJson(writer);
        JSONObject jsonResult = new JSONObject(writer.toString());
        JSONArray jsonArray = jsonResult.getJSONArray("entries");
        assertThat(jsonArray.length()).isEqualTo(2);
    }

    @Test
    public void testDeleteObsoleteData() throws Exception {
        long now = System.currentTimeMillis();

        // ALL / FULL mode (12h retention)
        PersistableBundle bAllExpired = new PersistableBundle();
        bAllExpired.putBoolean("is_limited_data", false);
        mDatabase.write(
                1000L,
                now - SqliteAuditLogDatabase.RETENTION_MODE_ALL_MILLIS - TimeUnit.HOURS.toMillis(1),
                123,
                "com.test",
                bAllExpired);

        PersistableBundle bAllActive = new PersistableBundle();
        bAllActive.putBoolean("is_limited_data", false);
        mDatabase.write(
                2000L,
                now - SqliteAuditLogDatabase.RETENTION_MODE_ALL_MILLIS + TimeUnit.HOURS.toMillis(1),
                123,
                "com.test",
                bAllActive);

        // LIMITED mode (72h retention)
        PersistableBundle bLimitedExpired = new PersistableBundle();
        bLimitedExpired.putBoolean("is_limited_data", true);
        mDatabase.write(
                3000L,
                now
                        - SqliteAuditLogDatabase.RETENTION_MODE_LIMITED_MILLIS
                        - TimeUnit.HOURS.toMillis(1),
                123,
                "com.test",
                bLimitedExpired);

        PersistableBundle bLimitedActive = new PersistableBundle();
        bLimitedActive.putBoolean("is_limited_data", true);
        mDatabase.write(
                4000L,
                now
                        - SqliteAuditLogDatabase.RETENTION_MODE_LIMITED_MILLIS
                        + TimeUnit.HOURS.toMillis(1),
                123,
                "com.test",
                bLimitedActive);

        // Run deletion & verify in DB directly
        try (SQLiteDatabase db =
                        SQLiteDatabase.openDatabase(
                                new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(),
                                null,
                                SQLiteDatabase.OPEN_READWRITE)) {
            int deleted = mDatabase.deleteObsoleteData(db);
            assertThat(deleted).isEqualTo(2);

            try (Cursor cursor =
                    db.query(
                            SqliteAuditLogSchema.TABLE_NAME,
                            new String[] {SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS},
                            null,
                            null,
                            null,
                            null,
                            null)) {
                assertThat(cursor.getCount()).isEqualTo(2);
                assertThat(cursor.moveToFirst()).isTrue();
                assertThat(cursor.getLong(0)).isEqualTo(2000L); // bAllActive
                assertThat(cursor.moveToNext()).isTrue();
                assertThat(cursor.getLong(0)).isEqualTo(4000L); // bLimitedActive
            }
        }
    }

    @Test
    public void testDeleteNonLimitedDataAndVacuum() throws Exception {
        long now = System.currentTimeMillis();

        PersistableBundle bAll = new PersistableBundle();
        bAll.putBoolean("is_limited_data", false);
        mDatabase.write(1000L, now - 3600 * 1000L, 123, "com.test", bAll);

        PersistableBundle bLimited = new PersistableBundle();
        bLimited.putBoolean("is_limited_data", true);
        mDatabase.write(2000L, now - 3600 * 1000L, 123, "com.test", bLimited);

        mDatabase.deleteNonLimitedDataAndVacuum();

        try (SQLiteDatabase db =
                        SQLiteDatabase.openDatabase(
                                new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(),
                                null,
                                SQLiteDatabase.OPEN_READONLY);
                Cursor cursor =
                        db.query(
                                SqliteAuditLogSchema.TABLE_NAME,
                                new String[] {SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS},
                                null,
                                null,
                                null,
                                null,
                                null)) {
            assertThat(cursor.getCount()).isEqualTo(1);
            assertThat(cursor.moveToFirst()).isTrue();
            assertThat(cursor.getLong(0)).isEqualTo(2000L);
        }
    }

    @Test
    public void testDeleteNonLimitedDataAndVacuum_whenNoNonLimitedRows_doesNotVacuum()
            throws Exception {
        long now = System.currentTimeMillis();
        PersistableBundle bLimited = new PersistableBundle();
        bLimited.putBoolean("is_limited_data", true);
        mDatabase.write(1000L, now - 3600 * 1000L, 123, "com.test", bLimited);

        mDatabase.deleteNonLimitedDataAndVacuum();

        List<AuditLogEntry> entries = mDatabase.read();
        assertThat(entries).hasSize(1);
    }

    @Test
    public void testDeleteObsoleteData_whenNoObsoleteRows_returnsZero() throws Exception {
        long now = System.currentTimeMillis();
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean("is_limited_data", false);
        mDatabase.write(1000L, now - 1000L, 123, "com.test", bundle);

        try (SQLiteDatabase db =
                        SQLiteDatabase.openDatabase(
                                new File(mFolder, SqliteAuditLogSchema.DATABASE_NAME).getPath(),
                                null,
                                SQLiteDatabase.OPEN_READWRITE)) {
            int deleted = mDatabase.deleteObsoleteData(db);
            assertThat(deleted).isEqualTo(0);
        }
    }

    @Test
    public void testExportToJson_emptyDatabase() throws Exception {
        StringWriter writer = new StringWriter();
        mDatabase.exportToJson(writer);
        assertThat(writer.toString()).isEqualTo(
                "{\"version\":" + SqliteAuditLogDatabase.JSON_EXPORT_VERSION + ",\"entries\":[]}");
    }

    @Test
    public void testExportToJson_withEntriesAndBundle() throws Exception {
        PersistableBundle clientBundle = new PersistableBundle();
        clientBundle.putString("testKey", "testVal");
        clientBundle.putInt("intKey", 42);
        PersistableBundle envelope = new PersistableBundle();
        envelope.putPersistableBundle(SqliteAuditLogDatabase.KEY_DATA_BUNDLE, clientBundle);

        long now = System.currentTimeMillis();
        mDatabase.write(1000L, now, 123, "com.test.pkg", envelope, "com.test.gateway");

        StringWriter writer = new StringWriter();
        mDatabase.exportToJson(writer);

        JSONObject jsonResult = new JSONObject(writer.toString());
        assertThat(jsonResult.getInt("version"))
                .isEqualTo(SqliteAuditLogDatabase.JSON_EXPORT_VERSION);
        JSONArray jsonArray = jsonResult.getJSONArray("entries");
        assertThat(jsonArray.length()).isEqualTo(1);

        JSONObject entryJson = jsonArray.getJSONObject(0);
        assertThat(entryJson.getLong("audit_realtime_nanos")).isEqualTo(1000L);
        assertThat(entryJson.getLong("audit_timestamp_millis")).isEqualTo(now);
        assertThat(entryJson.getInt("audited_uid")).isEqualTo(123);
        assertThat(entryJson.getString("audited_package_name")).isEqualTo("com.test.pkg");
        assertThat(entryJson.getString("gateway_package_name")).isEqualTo("com.test.gateway");

        JSONObject bundleJson = entryJson.getJSONObject("data_bundle");
        assertThat(bundleJson.getString("testKey")).isEqualTo("testVal");
        assertThat(bundleJson.getInt("intKey")).isEqualTo(42);
    }

    @Test
    public void testExportToJson_deeplyNestedBundle() throws Exception {
        PersistableBundle level3 = new PersistableBundle();
        level3.putString("level3Key", "level3Val");

        PersistableBundle level2 = new PersistableBundle();
        level2.putPersistableBundle("level3Bundle", level3);
        level2.putInt("level2Int", 200);

        PersistableBundle level1 = new PersistableBundle();
        level1.putPersistableBundle("level2Bundle", level2);
        level1.putString("level1String", "level1Val");

        PersistableBundle envelope = new PersistableBundle();
        envelope.putPersistableBundle(SqliteAuditLogDatabase.KEY_DATA_BUNDLE, level1);

        mDatabase.write(5000L, System.currentTimeMillis(), 999, "com.nested.pkg", envelope);

        StringWriter writer = new StringWriter();
        mDatabase.exportToJson(writer);

        JSONObject jsonResult = new JSONObject(writer.toString());
        assertThat(jsonResult.getInt("version"))
                .isEqualTo(SqliteAuditLogDatabase.JSON_EXPORT_VERSION);
        JSONArray jsonArray = jsonResult.getJSONArray("entries");
        assertThat(jsonArray.length()).isEqualTo(1);

        JSONObject rootBundle = jsonArray.getJSONObject(0).getJSONObject("data_bundle");
        assertThat(rootBundle.getString("level1String")).isEqualTo("level1Val");

        JSONObject l2Bundle = rootBundle.getJSONObject("level2Bundle");
        assertThat(l2Bundle.getInt("level2Int")).isEqualTo(200);

        JSONObject l3Bundle = l2Bundle.getJSONObject("level3Bundle");
        assertThat(l3Bundle.getString("level3Key")).isEqualTo("level3Val");
    }

    @Test
    public void testExportToJson_largePayloadAndByteArray() throws Exception {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putString("interface_name", "com.android.server.IExampleService");
        bundle.putString("method_name", "executeOperation");

        // 10 KB string payload
        StringBuilder largePayloadBuilder = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            largePayloadBuilder.append("0123456789");
        }
        String largePayload = largePayloadBuilder.toString();
        bundle.putString("payload", largePayload);

        PersistableBundle envelope = new PersistableBundle();
        envelope.putPersistableBundle(SqliteAuditLogDatabase.KEY_DATA_BUNDLE, bundle);

        mDatabase.write(7000L, System.currentTimeMillis(), 777, "com.large.payload.pkg", envelope);

        StringWriter writer = new StringWriter();
        mDatabase.exportToJson(writer);

        JSONObject jsonResult = new JSONObject(writer.toString());
        assertThat(jsonResult.getInt("version"))
                .isEqualTo(SqliteAuditLogDatabase.JSON_EXPORT_VERSION);
        JSONArray jsonArray = jsonResult.getJSONArray("entries");
        assertThat(jsonArray.length()).isEqualTo(1);

        JSONObject entryJson = jsonArray.getJSONObject(0);
        assertThat(entryJson.getString("audited_package_name"))
                .isEqualTo("com.large.payload.pkg");

        JSONObject dataBundle = entryJson.getJSONObject("data_bundle");
        assertThat(dataBundle.getString("interface_name"))
                .isEqualTo("com.android.server.IExampleService");
        assertThat(dataBundle.getString("method_name")).isEqualTo("executeOperation");
        assertThat(dataBundle.getString("payload")).isEqualTo(largePayload);
        assertThat(dataBundle.getString("payload").length()).isEqualTo(10000);
    }

    @Test
    public void testExportToJson_allSupportedTypesAndNulls() throws Exception {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putBoolean("boolKey", true);
        bundle.putLong("longKey", 123456789L);
        bundle.putDouble("doubleKey", 3.14159);
        bundle.putBooleanArray("boolArr", new boolean[] {true, false});
        bundle.putIntArray("intArr", new int[] {1, 2, 3});
        bundle.putLongArray("longArr", new long[] {10L, 20L});
        bundle.putDoubleArray("doubleArr", new double[] {1.1, 2.2});
        bundle.putStringArray("strArr", new String[] {"a", "b"});

        PersistableBundle envelope = new PersistableBundle();
        envelope.putPersistableBundle(SqliteAuditLogDatabase.KEY_DATA_BUNDLE, bundle);

        mDatabase.write(
                1000L,
                System.currentTimeMillis(),
                123,
                "com.test.pkg",
                envelope);

        StringWriter writer = new StringWriter();
        mDatabase.exportToJson(writer);

        JSONObject jsonResult = new JSONObject(writer.toString());
        assertThat(jsonResult.getInt("version"))
                .isEqualTo(SqliteAuditLogDatabase.JSON_EXPORT_VERSION);
        JSONArray jsonArray = jsonResult.getJSONArray("entries");
        assertThat(jsonArray.length()).isEqualTo(1);

        JSONObject entryJson = jsonArray.getJSONObject(0);
        assertThat(entryJson.has("gateway_package_name")).isFalse();
        assertThat(entryJson.has("trigger")).isFalse();

        JSONObject bundleJson = entryJson.getJSONObject("data_bundle");
        assertThat(bundleJson.getBoolean("boolKey")).isTrue();
        assertThat(bundleJson.getLong("longKey")).isEqualTo(123456789L);
        assertThat(bundleJson.getDouble("doubleKey")).isEqualTo(3.14159);

        JSONArray boolArr = bundleJson.getJSONArray("boolArr");
        assertThat(boolArr.getBoolean(0)).isTrue();
        assertThat(boolArr.getBoolean(1)).isFalse();

        JSONArray intArr = bundleJson.getJSONArray("intArr");
        assertThat(intArr.getInt(0)).isEqualTo(1);

        JSONArray longArr = bundleJson.getJSONArray("longArr");
        assertThat(longArr.getLong(0)).isEqualTo(10L);

        JSONArray doubleArr = bundleJson.getJSONArray("doubleArr");
        assertThat(doubleArr.getDouble(0)).isEqualTo(1.1);

        JSONArray strArr = bundleJson.getJSONArray("strArr");
        assertThat(strArr.getString(0)).isEqualTo("a");
    }

    @Test
    public void testExportToJson_corruptedBlob() throws Exception {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putString("validKey", "validVal");

        mDatabase.write(9000L, System.currentTimeMillis(), 456, "com.corrupt.pkg", bundle);

        StringWriter writer = new StringWriter();
        mDatabase.exportToJson(writer);

        JSONObject jsonResult = new JSONObject(writer.toString());
        assertThat(jsonResult.getInt("version"))
                .isEqualTo(SqliteAuditLogDatabase.JSON_EXPORT_VERSION);
        JSONArray jsonArray = jsonResult.getJSONArray("entries");
        assertThat(jsonArray.length()).isEqualTo(1);

        JSONObject entryJson = jsonArray.getJSONObject(0);
        assertThat(entryJson.getString("audited_package_name")).isEqualTo("com.corrupt.pkg");
    }

    @Test
    public void testExportToJson_nanAndInfinityDoublesAsNull() throws Exception {
        PersistableBundle bundle = new PersistableBundle();
        bundle.putDouble("nanKey", Double.NaN);
        bundle.putDouble("posInfKey", Double.POSITIVE_INFINITY);
        bundle.putDouble("negInfKey", Double.NEGATIVE_INFINITY);
        bundle.putDoubleArray(
                "doubleArrKey",
                new double[] {
                    Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 42.0
                });

        PersistableBundle envelope = new PersistableBundle();
        envelope.putPersistableBundle(SqliteAuditLogDatabase.KEY_DATA_BUNDLE, bundle);

        mDatabase.write(1000L, System.currentTimeMillis(), 123, "com.test.pkg", envelope);

        StringWriter writer = new StringWriter();
        mDatabase.exportToJson(writer);

        String jsonOutput = writer.toString();
        assertThat(jsonOutput).contains("\"nanKey\":null");
        assertThat(jsonOutput).contains("\"posInfKey\":null");
        assertThat(jsonOutput).contains("\"negInfKey\":null");
        assertThat(jsonOutput).contains("\"doubleArrKey\":[null,null,null,42.0]");
    }

    private void assertDataBundleKeysExact(JSONObject entry, String... expectedKeys)
            throws Exception {
        JSONObject dataBundle = entry.optJSONObject(SqliteAuditLogSchema.COLUMN_DATA_BUNDLE);
        if (expectedKeys.length == 0) {
            assertThat(dataBundle).isNull();
        } else {
            assertThat(dataBundle).isNotNull();
            assertThat(dataBundle.length()).isEqualTo(expectedKeys.length);
            for (String key : expectedKeys) {
                assertThat(dataBundle.has(key)).isTrue();
            }
            assertThat(dataBundle.has(SqliteAuditLogSchema.COLUMN_ENTRY_TYPE)).isFalse();
            assertThat(dataBundle.has(SqliteAuditLogSchema.COLUMN_FEATURE)).isFalse();
            assertThat(dataBundle.has(SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA)).isFalse();
        }
    }

    @Test
    public void testExportToJson_nativeBinderTransaction_allColumnsAndExactBundle()
            throws Exception {
        PersistableBundle nativeBundle = new PersistableBundle();
        nativeBundle.putString("interface_name", "android.content.IContentProvider");
        nativeBundle.putString("method_name", "#1");
        PersistableBundle envelope = new PersistableBundle();
        envelope.putInt(
                AuditLogBundleKeys.ENTRY_TYPE, AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);
        envelope.putInt(AuditLogBundleKeys.FEATURE, AuditLogDataEntry.FEATURE_UNSET);
        envelope.putBoolean(SqliteAuditLogDatabase.KEY_IS_LIMITED_DATA, false);
        envelope.putPersistableBundle(SqliteAuditLogDatabase.KEY_DATA_BUNDLE, nativeBundle);
        StringWriter writer = new StringWriter();

        mDatabase.write(
                1000L,
                System.currentTimeMillis(),
                10175,
                "com.android.as.oss",
                envelope);
        mDatabase.exportToJson(writer);

        JSONObject entry =
                new JSONObject(writer.toString()).getJSONArray("entries").getJSONObject(0);
        assertThat(entry.has(SqliteAuditLogSchema.COLUMN_ID)).isTrue();
        assertThat(entry.getBoolean(SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA)).isFalse();
        assertThat(entry.getLong(SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS))
                .isEqualTo(1000L);
        assertThat(entry.getLong(SqliteAuditLogSchema.COLUMN_AUDIT_TIMESTAMP_MILLIS))
                .isGreaterThan(0L);
        assertThat(entry.getInt(SqliteAuditLogSchema.COLUMN_AUDITED_UID)).isEqualTo(10175);
        assertThat(entry.getString(SqliteAuditLogSchema.COLUMN_AUDITED_PACKAGE_NAME))
                .isEqualTo("com.android.as.oss");
        assertThat(entry.optString(SqliteAuditLogSchema.COLUMN_GATEWAY_PACKAGE_NAME, null))
                .isNull();
        assertThat(entry.getInt(SqliteAuditLogSchema.COLUMN_ENTRY_TYPE))
                .isEqualTo(AuditLogDataEntry.ENTRY_TYPE_BINDER_TRANSACTION);
        assertThat(entry.getInt(SqliteAuditLogSchema.COLUMN_FEATURE))
                .isEqualTo(AuditLogDataEntry.FEATURE_UNSET);
        assertThat(entry.optString(SqliteAuditLogSchema.COLUMN_TRIGGER, null)).isNull();
        assertThat(entry.optString(SqliteAuditLogSchema.COLUMN_EGRESS_PACKAGE_NAME, null))
                .isNull();
        assertThat(entry.getInt(SqliteAuditLogSchema.COLUMN_DESTINATION_UID)).isEqualTo(-1);
        assertThat(entry.optString(SqliteAuditLogSchema.COLUMN_QUERY, null)).isNull();
        assertThat(entry.optString(SqliteAuditLogSchema.COLUMN_RESPONSE, null)).isNull();
        assertDataBundleKeysExact(entry, "interface_name", "method_name");
    }

    @Test
    public void testExportToJson_proactiveAssistance_allColumnsAndExactBundle() throws Exception {
        PersistableBundle egressBundle = new PersistableBundle();
        egressBundle.putString(
                AuditLogBundleKeys.TRIGGER, "com.android.apps.nexuslauncher");
        egressBundle.putString(AuditLogBundleKeys.EGRESS_PACKAGE_NAME, "com.android.as");
        egressBundle.putInt(AuditLogBundleKeys.DESTINATION_UID, 10100);
        egressBundle.putString(AuditLogBundleKeys.QUERY, "what is on my schedule?");
        egressBundle.putString(AuditLogBundleKeys.RESPONSE, "meeting at 2 PM");
        egressBundle.putString(AuditLogBundleKeys.SESSION_ID, "session_12345");
        PersistableBundle envelope = new PersistableBundle();
        envelope.putInt(
                AuditLogBundleKeys.ENTRY_TYPE, AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE);
        envelope.putInt(
                AuditLogBundleKeys.FEATURE, AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE);
        envelope.putBoolean(SqliteAuditLogDatabase.KEY_IS_LIMITED_DATA, true);
        envelope.putString(
                AuditLogBundleKeys.TRIGGER, "com.android.apps.nexuslauncher");
        envelope.putString(AuditLogBundleKeys.EGRESS_PACKAGE_NAME, "com.android.as");
        envelope.putInt(AuditLogBundleKeys.DESTINATION_UID, 10100);
        envelope.putString(AuditLogBundleKeys.QUERY, "what is on my schedule?");
        envelope.putString(AuditLogBundleKeys.RESPONSE, "meeting at 2 PM");
        envelope.putPersistableBundle(SqliteAuditLogDatabase.KEY_DATA_BUNDLE, egressBundle);
        StringWriter writer = new StringWriter();

        mDatabase.write(
                1000L, System.currentTimeMillis(), Process.SYSTEM_UID, "android", envelope);
        mDatabase.exportToJson(writer);

        JSONObject entry =
                new JSONObject(writer.toString()).getJSONArray("entries").getJSONObject(0);
        assertThat(entry.has(SqliteAuditLogSchema.COLUMN_ID)).isTrue();
        assertThat(entry.getBoolean(SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA)).isTrue();
        assertThat(entry.getLong(SqliteAuditLogSchema.COLUMN_AUDIT_REALTIME_NANOS))
                .isEqualTo(1000L);
        assertThat(entry.getLong(SqliteAuditLogSchema.COLUMN_AUDIT_TIMESTAMP_MILLIS))
                .isGreaterThan(0L);
        assertThat(entry.getInt(SqliteAuditLogSchema.COLUMN_AUDITED_UID))
                .isEqualTo(Process.SYSTEM_UID);
        assertThat(entry.getString(SqliteAuditLogSchema.COLUMN_AUDITED_PACKAGE_NAME))
                .isEqualTo("android");
        assertThat(entry.optString(SqliteAuditLogSchema.COLUMN_GATEWAY_PACKAGE_NAME, null))
                .isNull();
        assertThat(entry.getInt(SqliteAuditLogSchema.COLUMN_ENTRY_TYPE))
                .isEqualTo(AuditLogDataEntry.ENTRY_TYPE_PROACTIVE_ASSISTANCE);
        assertThat(entry.getInt(SqliteAuditLogSchema.COLUMN_FEATURE))
                .isEqualTo(AuditLogDataEntry.FEATURE_PROACTIVE_ASSISTANCE);
        assertThat(entry.getString(SqliteAuditLogSchema.COLUMN_TRIGGER))
                .isEqualTo("com.android.apps.nexuslauncher");
        assertThat(entry.getString(SqliteAuditLogSchema.COLUMN_EGRESS_PACKAGE_NAME))
                .isEqualTo("com.android.as");
        assertThat(entry.getInt(SqliteAuditLogSchema.COLUMN_DESTINATION_UID)).isEqualTo(10100);
        assertThat(entry.getString(SqliteAuditLogSchema.COLUMN_QUERY))
                .isEqualTo("what is on my schedule?");
        assertThat(entry.getString(SqliteAuditLogSchema.COLUMN_RESPONSE))
                .isEqualTo("meeting at 2 PM");
        assertDataBundleKeysExact(
                entry,
                AuditLogBundleKeys.TRIGGER,
                AuditLogBundleKeys.EGRESS_PACKAGE_NAME,
                AuditLogBundleKeys.DESTINATION_UID,
                AuditLogBundleKeys.QUERY,
                AuditLogBundleKeys.RESPONSE,
                AuditLogBundleKeys.SESSION_ID);
    }

    @Test
    public void testExportToJson_pcsGatewayNetwork_allColumnsAndExactBundle() throws Exception {
        PersistableBundle pcsBundle = new PersistableBundle();
        pcsBundle.putString(
                AuditLogBundleKeys.URL, "https://astrea-gateway.example.com/v1/egress");
        pcsBundle.putString(AuditLogBundleKeys.QUERY, "{\"request_id\":500}");
        pcsBundle.putString(AuditLogBundleKeys.RESPONSE, "{\"status\":200}");
        pcsBundle.putString("custom_pcs_flag", "enabled");
        PersistableBundle envelope = new PersistableBundle();
        envelope.putInt(
                AuditLogBundleKeys.ENTRY_TYPE, AuditLogDataEntry.ENTRY_TYPE_PCC_GATEWAY_NETWORK);
        envelope.putInt(AuditLogBundleKeys.FEATURE, AuditLogDataEntry.FEATURE_UNSET);
        envelope.putBoolean(SqliteAuditLogDatabase.KEY_IS_LIMITED_DATA, true);
        envelope.putString(
                AuditLogBundleKeys.QUERY, "{\"request_id\":500}");
        envelope.putString(AuditLogBundleKeys.RESPONSE, "{\"status\":200}");
        envelope.putPersistableBundle(SqliteAuditLogDatabase.KEY_DATA_BUNDLE, pcsBundle);
        StringWriter writer = new StringWriter();

        mDatabase.write(
                1000L,
                System.currentTimeMillis(),
                10175,
                "com.android.as.oss",
                envelope,
                "com.android.as.oss");
        mDatabase.exportToJson(writer);

        JSONObject entry =
                new JSONObject(writer.toString()).getJSONArray("entries").getJSONObject(0);
        assertThat(entry.getBoolean(SqliteAuditLogSchema.COLUMN_IS_LIMITED_DATA)).isTrue();
        assertThat(entry.getInt(SqliteAuditLogSchema.COLUMN_AUDITED_UID)).isEqualTo(10175);
        assertThat(entry.getString(SqliteAuditLogSchema.COLUMN_AUDITED_PACKAGE_NAME))
                .isEqualTo("com.android.as.oss");
        assertThat(entry.getString(SqliteAuditLogSchema.COLUMN_GATEWAY_PACKAGE_NAME))
                .isEqualTo("com.android.as.oss");
        assertThat(entry.getInt(SqliteAuditLogSchema.COLUMN_ENTRY_TYPE))
                .isEqualTo(AuditLogDataEntry.ENTRY_TYPE_PCC_GATEWAY_NETWORK);
        assertThat(entry.getInt(SqliteAuditLogSchema.COLUMN_FEATURE))
                .isEqualTo(AuditLogDataEntry.FEATURE_UNSET);
        assertThat(entry.getString(SqliteAuditLogSchema.COLUMN_QUERY))
                .isEqualTo("{\"request_id\":500}");
        assertThat(entry.getString(SqliteAuditLogSchema.COLUMN_RESPONSE))
                .isEqualTo("{\"status\":200}");
        assertDataBundleKeysExact(
                entry,
                AuditLogBundleKeys.URL,
                AuditLogBundleKeys.QUERY,
                AuditLogBundleKeys.RESPONSE,
                "custom_pcs_flag");
    }

    @Test
    public void testWriteAndRead_emptyClientBundle() {
        PersistableBundle envelope = new PersistableBundle();
        envelope.putPersistableBundle(
                SqliteAuditLogDatabase.KEY_DATA_BUNDLE, new PersistableBundle());

        mDatabase.write(
                1000L, System.currentTimeMillis(), 10175, "com.example.app", envelope);

        List<AuditLogEntry> entries = mDatabase.read();
        assertThat(entries).hasSize(1);
        PersistableBundle readBundle = entries.get(0).getBundle();
        assertThat(readBundle.getBoolean(SqliteAuditLogDatabase.KEY_IS_LIMITED_DATA)).isFalse();
        readBundle.remove(SqliteAuditLogDatabase.KEY_IS_LIMITED_DATA);
        assertThat(readBundle.isEmpty()).isTrue();
    }
}
