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

import static com.android.server.people.prediction.utils.CursorUtils.getStringOrNull;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.Closeable;

/** Wrapper class for creating an in-memory SQLite database for testing. */
final class TestDatabase implements Closeable {
    static final String APP_PACKAGE_TABLE = "app_package";
    static final String CONTACT_EDGE_TABLE = "contact_edge";
    static final String SHORTCUT_EDGE_TABLE = "shortcut_edge";
    static final String CEDGE_CONTACT_ID_IDX = "cedge_contactid_idx";
    static final String CEDGE_FIELD_ID_IDX = "cedge_fieldid_idx";
    static final String SEDGE_SHORTCUT_ID_IDX = "sedge_shortcutid_idx";
    static final String SEDGE_FIELD_ID_IDX = "sedge_fieldid_idx";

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

    boolean hasIndex(String tableName, String indexName) {
        try (Cursor cursor = queryAll("sqlite_master")) {
            while (cursor.moveToNext()) {
                if (!"index".equals(getStringOrNull(cursor, "type"))) {
                    continue;
                }
                if (!tableName.equals(getStringOrNull(cursor, "tbl_name"))) {
                    continue;
                }
                if (indexName.equals(getStringOrNull(cursor, "name"))) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public void close() {
        mDb.close();
    }
}
