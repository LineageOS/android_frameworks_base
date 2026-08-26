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

import com.android.internal.annotations.VisibleForTesting;

/** Defines the database tables and columns schema for SQLite Audit Logging. */
final class SqliteAuditLogSchema {
    private SqliteAuditLogSchema() {}

    static final String DATABASE_NAME = "audit_logs.db";
    static final int DATABASE_VERSION = 3;

    @VisibleForTesting static final String TABLE_NAME = "audit_logs";
    @VisibleForTesting static final String COLUMN_ID = "id";
    @VisibleForTesting static final String COLUMN_IS_LIMITED_DATA = "is_limited_data";
    @VisibleForTesting static final String COLUMN_AUDIT_REALTIME_NANOS = "audit_realtime_nanos";
    @VisibleForTesting static final String COLUMN_AUDIT_TIMESTAMP_MILLIS = "audit_timestamp_millis";
    @VisibleForTesting static final String COLUMN_AUDITED_UID = "audited_uid";
    @VisibleForTesting static final String COLUMN_AUDITED_PACKAGE_NAME = "audited_package_name";
    @VisibleForTesting static final String COLUMN_GATEWAY_PACKAGE_NAME = "gateway_package_name";

    @VisibleForTesting static final String COLUMN_FEATURE = "feature";
    @VisibleForTesting static final String COLUMN_ENTRY_TYPE = "entry_type";
    @VisibleForTesting static final String COLUMN_TRIGGER = "trigger";
    @VisibleForTesting static final String COLUMN_EGRESS_PACKAGE_NAME = "egress_package_name";
    @VisibleForTesting static final String COLUMN_DESTINATION_UID = "destination_uid";
    @VisibleForTesting static final String COLUMN_QUERY = "query";
    @VisibleForTesting static final String COLUMN_RESPONSE = "response";

    @VisibleForTesting static final String COLUMN_DATA_BUNDLE = "data_bundle";

    static final String CREATE_TABLE_SQL =
            "CREATE TABLE "
                    + TABLE_NAME
                    + " ("
                    + COLUMN_ID
                    + " INTEGER PRIMARY KEY, "
                    + COLUMN_IS_LIMITED_DATA
                    + " INTEGER NOT NULL DEFAULT 0, "
                    + COLUMN_AUDIT_REALTIME_NANOS
                    + " INTEGER NOT NULL, "
                    + COLUMN_AUDIT_TIMESTAMP_MILLIS
                    + " INTEGER NOT NULL, "
                    + COLUMN_AUDITED_UID
                    + " INTEGER NOT NULL, "
                    + COLUMN_AUDITED_PACKAGE_NAME
                    + " TEXT NOT NULL, "
                    + COLUMN_GATEWAY_PACKAGE_NAME
                    + " TEXT, "
                    + COLUMN_FEATURE
                    + " INTEGER NOT NULL DEFAULT 0, "
                    + COLUMN_ENTRY_TYPE
                    + " INTEGER NOT NULL DEFAULT 0, "
                    + COLUMN_TRIGGER
                    + " TEXT, "
                    + COLUMN_EGRESS_PACKAGE_NAME
                    + " TEXT, "
                    + COLUMN_DESTINATION_UID
                    + " INTEGER NOT NULL DEFAULT -1, "
                    + COLUMN_QUERY
                    + " TEXT, "
                    + COLUMN_RESPONSE
                    + " TEXT, "
                    + COLUMN_DATA_BUNDLE
                    + " BLOB NOT NULL"
                    + ") STRICT;";

    static final String CREATE_INDEX_ENTRY_TYPE_TIMESTAMP_SQL =
            "CREATE INDEX idx_audit_logs_entry_type_timestamp ON "
                    + TABLE_NAME
                    + " ("
                    + COLUMN_ENTRY_TYPE
                    + ", "
                    + COLUMN_AUDIT_TIMESTAMP_MILLIS
                    + ");";

    static final String CREATE_INDEX_TIMESTAMP_SQL =
            "CREATE INDEX idx_audit_logs_timestamp ON "
                    + TABLE_NAME
                    + " ("
                    + COLUMN_AUDIT_TIMESTAMP_MILLIS
                    + ");";

    static final String CREATE_INDEX_IS_LIMITED_DATA_TIMESTAMP_SQL =
            "CREATE INDEX idx_audit_logs_is_limited_data_timestamp ON "
                    + TABLE_NAME
                    + " ("
                    + COLUMN_IS_LIMITED_DATA
                    + ", "
                    + COLUMN_AUDIT_TIMESTAMP_MILLIS
                    + ");";

    static final String DROP_TABLE_SQL = "DROP TABLE IF EXISTS " + TABLE_NAME;
}
