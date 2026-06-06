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

import android.annotation.NonNull;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Environment;

import com.android.server.people.prediction.linkage.EntityEdgeContract.AppPackage;
import com.android.server.people.prediction.linkage.EntityEdgeContract.ContactEdge;
import com.android.server.people.prediction.linkage.EntityEdgeContract.ShortcutEdge;

/** SQLite database helper for reading and writing entity edges. */
/* package */ final class EntityEdgeDbHelper extends SQLiteOpenHelper {
    private static final int DB_VERSION = 1;
    private static final String DB_NAME = "pwm_entity_edge.db";

    /* package */ EntityEdgeDbHelper(@NonNull Context context) {
        super(
                context,
                Environment.buildPath(
                                Environment.getDataSystemCeDirectory(context.getUserId()), DB_NAME)
                        .getPath(),
                DB_VERSION,
                new SQLiteDatabase.OpenParams.Builder()
                        .addOpenFlags(SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING)
                        .setSynchronousMode(SQLiteDatabase.SYNC_MODE_NORMAL)
                        .build());
    }

    @Override
    public void onCreate(@NonNull SQLiteDatabase db) {
        db.execSQL(AppPackage.SQL_CREATE_TABLE);
        db.execSQL(ContactEdge.SQL_CREATE_TABLE);
        for (String indexSql : ContactEdge.SQL_CREATE_INDICES) {
            db.execSQL(indexSql);
        }
        db.execSQL(ShortcutEdge.SQL_CREATE_TABLE);
        for (String indexSql : ShortcutEdge.SQL_CREATE_INDICES) {
            db.execSQL(indexSql);
        }
    }

    @Override
    public void onUpgrade(@NonNull SQLiteDatabase db, int oldVersion, int newVersion) {
        db.execSQL(AppPackage.SQL_DROP_TABLE);
        db.execSQL(ContactEdge.SQL_DROP_TABLE);
        db.execSQL(ShortcutEdge.SQL_DROP_TABLE);
        onCreate(db);
    }
}
