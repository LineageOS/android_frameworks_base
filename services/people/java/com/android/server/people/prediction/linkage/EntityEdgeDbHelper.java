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

import static com.android.server.people.prediction.linkage.EntityEdgeContract.qualify;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Environment;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.LongSparseArray;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.people.prediction.linkage.EntityEdgeContract.AppPackage;
import com.android.server.people.prediction.linkage.EntityEdgeContract.ContactEdge;
import com.android.server.people.prediction.linkage.EntityEdgeContract.CoupledEdge;
import com.android.server.people.prediction.linkage.EntityEdgeContract.ShortcutEdge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

/**
 * SQLite database helper for reading and writing entity edges.
 *
 * <p>When calling the methods for modifying/reading the tables, make sure the number of selection
 * arguments does not exceed the SQLite limit of 999.
 */
/* package */ final class EntityEdgeDbHelper extends SQLiteOpenHelper {
    private static final int DB_VERSION = 1;
    private static final String DB_NAME = "pwm_entity_edge.db";
    private static final String[] APP_PACKAGE_ID_PROJECTION = new String[] {AppPackage._ID};
    private static final String[] APP_PACKAGE_PROJECTION =
            new String[] {AppPackage._ID, AppPackage.NAME};

    /* package */ EntityEdgeDbHelper(@NonNull Context context) {
        this(
                context,
                Environment.buildPath(
                                Environment.getDataSystemCeDirectory(context.getUserId()), DB_NAME)
                        .getPath());
    }

    @VisibleForTesting
    /* package */ EntityEdgeDbHelper(@NonNull Context context, @NonNull String dbPath) {
        super(
                context,
                dbPath,
                DB_VERSION,
                new SQLiteDatabase.OpenParams.Builder()
                        .addOpenFlags(SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING)
                        .setSynchronousMode(SQLiteDatabase.SYNC_MODE_NORMAL)
                        .build());
    }

    /**
     * Executes write and/or read access to the database in a single transaction.
     *
     * @param operation The function that runs inside the transaction with the passed-in database.
     * @return The result of the transaction.
     */
    @Nullable
    /* package */ <T> T writableTransaction(@NonNull Function<SQLiteDatabase, T> operation) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransactionNonExclusive();
        return completeTransaction(db, operation);
    }

    /**
     * Executes read access to the database in a single read-only transaction.
     *
     * @param operation The function that runs inside the transaction with the passed-in database.
     * @return The result of the transaction.
     */
    @Nullable
    /* package */ <T> T readOnlyTransaction(@NonNull Function<SQLiteDatabase, T> operation) {
        SQLiteDatabase db = getReadableDatabase();
        db.beginTransactionReadOnly();
        return completeTransaction(db, operation);
    }

    @Nullable
    private static <T> T completeTransaction(
            @NonNull SQLiteDatabase db, @NonNull Function<SQLiteDatabase, T> operation) {
        T result = null;
        try {
            result = operation.apply(db);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
            return result;
        }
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

    /**
     * Inserts the given contacts into the contact edge table.
     *
     * @param db The database to insert into.
     * @param contacts The contacts to insert.
     */
    /* package */ static void insertContacts(
            @NonNull SQLiteDatabase db, @NonNull LongSparseArray<ArraySet<EntityField>> contacts) {
        for (int i = 0; i < contacts.size(); i++) {
            long contactId = contacts.keyAt(i);
            ArraySet<EntityField> fields = contacts.valueAt(i);
            for (int j = 0; j < fields.size(); j++) {
                EntityField field = fields.valueAt(j);
                ContentValues values = new ContentValues(/* size= */ 3);
                values.put(ContactEdge.CONTACT_ID, contactId);
                values.put(ContactEdge.FIELD_TYPE, field.type());
                values.put(ContactEdge.FIELD_ID, field.id());
                db.insert(ContactEdge.TABLE_NAME, /* nullColumnHack= */ null, values);
            }
        }
    }

    /**
     * Inserts the given shortcuts into the shortcut edge table.
     *
     * @param db The database to insert into.
     * @param shortcuts The shortcuts to insert.
     */
    /* package */ static void insertShortcuts(
            @NonNull SQLiteDatabase db,
            @NonNull ArrayMap<String, ArrayMap<String, ArraySet<String>>> shortcuts) {
        LongSparseArray<ArrayMap<String, ArraySet<String>>> appPkgIdToShortcuts =
                rekeyByAppPackageId(db, shortcuts, /* insertIfAbsent= */ true);
        for (int i = 0; i < appPkgIdToShortcuts.size(); i++) {
            long appPkgId = appPkgIdToShortcuts.keyAt(i);
            ArrayMap<String, ArraySet<String>> shortcutIdToFields = appPkgIdToShortcuts.valueAt(i);
            for (int j = 0; j < shortcutIdToFields.size(); j++) {
                String shortcutId = shortcutIdToFields.keyAt(j);
                ArraySet<String> fields = shortcutIdToFields.valueAt(j);
                for (int k = 0; k < fields.size(); k++) {
                    ContentValues values = new ContentValues(/* size= */ 3);
                    values.put(ShortcutEdge.APP_PACKAGE_ID, appPkgId);
                    values.put(ShortcutEdge.SHORTCUT_ID, shortcutId);
                    values.put(ShortcutEdge.FIELD_ID, fields.valueAt(k));
                    db.insert(ShortcutEdge.TABLE_NAME, /* nullColumnHack= */ null, values);
                }
            }
        }
    }

    /**
     * Finds the given contacts by their contact IDs and deletes them from the contact edge table.
     *
     * @param db The database to delete from.
     * @param contactIds The contact IDs of the contacts to delete.
     */
    /* package */ static void deleteByContactIds(
            @NonNull SQLiteDatabase db, @NonNull ArraySet<Long> contactIds) {
        int numContactIds = contactIds.size();
        if (numContactIds <= 0) {
            return;
        }
        String[] selectionArgs = new String[numContactIds];
        for (int i = 0; i < numContactIds; i++) {
            selectionArgs[i] = String.valueOf(contactIds.valueAt(i));
        }
        db.delete(
                ContactEdge.TABLE_NAME,
                ContactEdge.CONTACT_ID + isIn(numContactIds),
                selectionArgs);
    }

    /**
     * Deletes the given app packages from the app package table and deletes the shortcuts
     * associated with them from the shortcut edge tables.
     *
     * @param db The database to delete from.
     * @param appPackages The app packages to delete.
     */
    /* package */ static void deleteByAppPackages(
            @NonNull SQLiteDatabase db, @NonNull ArraySet<String> appPackages) {
        ArraySet<Long> appPkgIds = new ArraySet<>();
        try (Cursor cursor =
                getAppPackageIds(
                        db, APP_PACKAGE_ID_PROJECTION, appPackages.toArray(new String[0]))) {
            int idIdx = cursor.getColumnIndexOrThrow(AppPackage._ID);
            while (cursor.moveToNext()) {
                Long appPkgId = cursor.isNull(idIdx) ? null : cursor.getLong(idIdx);
                if (appPkgId != null && appPkgId >= 0) {
                    appPkgIds.add(appPkgId);
                }
            }
        }
        int numAppPkgIds = appPkgIds.size();
        if (numAppPkgIds <= 0) {
            return;
        }
        String isInAppPkgIds = isIn(numAppPkgIds);
        String[] selectionArgs = new String[numAppPkgIds];
        for (int i = 0; i < numAppPkgIds; i++) {
            selectionArgs[i] = String.valueOf(appPkgIds.valueAt(i));
        }
        db.delete(
                ShortcutEdge.TABLE_NAME,
                ShortcutEdge.APP_PACKAGE_ID + isInAppPkgIds,
                selectionArgs);
        db.delete(AppPackage.TABLE_NAME, AppPackage._ID + isInAppPkgIds, selectionArgs);
    }

    /**
     * Queries the contact-centric coupled edges from the contact-to-shortcut joined linkage view.
     * All edges matching any of the contact IDs or field IDs are returned. If both contact IDs and
     * field IDs are empty, all contact-centric edges in the database are returned.
     *
     * @param db The database to query from.
     * @param contactIds The contact IDs to query by.
     * @param fieldIds The field IDs to query by.
     * @return The contact-centric coupled edges.
     */
    /* package */ static ArraySet<CoupledEdge> getContactCentricEdges(
            @NonNull SQLiteDatabase db,
            @NonNull ArraySet<Long> contactIds,
            @NonNull ArraySet<String> fieldIds) {
        List<String> selections = new ArrayList<>(/* initialCapacity= */ 2);
        int numContactIds = contactIds.size();
        if (numContactIds > 0) {
            selections.add(ContactEdge.CONTACT_ID + isIn(numContactIds));
        }
        int numFieldIds = fieldIds.size();
        if (numFieldIds > 0) {
            selections.add(
                    qualify(ContactEdge.TABLE_NAME, ContactEdge.FIELD_ID) + isIn(numFieldIds));
        }
        String[] selectionArgs = new String[numContactIds + numFieldIds];
        int index = 0;
        for (int i = 0; i < numContactIds; i++) {
            selectionArgs[index++] = String.valueOf(contactIds.valueAt(i));
        }
        for (int i = 0; i < numFieldIds; i++) {
            selectionArgs[index++] = fieldIds.valueAt(i);
        }

        String query = CoupledEdge.CONTACT_TO_SHORTCUT_TABLE;
        if (!selections.isEmpty()) {
            query += " WHERE " + TextUtils.join(" OR ", selections);
        }
        return queryCoupledEdges(db, query, selectionArgs);
    }

    /**
     * Queries the shortcut-centric coupled edges from the shortcut-to-contact joined linkage view.
     * All edges matching any of the shortcut IDs or field IDs are returned. If both shortcut IDs
     * and field IDs are empty, all shortcut-centric edges in the database are returned.
     *
     * @param db The database to query from.
     * @param shortcutIds The shortcut IDs to query by.
     * @param fieldIds The field IDs to query by.
     * @return The shortcut-centric coupled edges.
     */
    /* package */ static ArraySet<CoupledEdge> getShortcutCentricEdges(
            @NonNull SQLiteDatabase db,
            @NonNull ArrayMap<String, ArraySet<String>> shortcutIds,
            @NonNull ArraySet<String> fieldIds) {
        int numFieldIds = fieldIds.size();
        List<String> selections = new ArrayList<>(shortcutIds.size() + (numFieldIds > 0 ? 1 : 0));
        int argSize = numFieldIds;
        for (int i = 0; i < shortcutIds.size(); i++) {
            argSize += shortcutIds.valueAt(i).size() + 1;
        }
        String[] selectionArgs = new String[argSize];
        int argIndex = 0;
        for (int i = 0; i < shortcutIds.size(); i++) {
            ArraySet<String> ids = shortcutIds.valueAt(i);
            selections.add(isShortcutIdIn(AppPackage.NAME, ids.size()));
            selectionArgs[argIndex++] = shortcutIds.keyAt(i);
            for (int j = 0; j < ids.size(); j++) {
                selectionArgs[argIndex++] = ids.valueAt(j);
            }
        }
        if (numFieldIds > 0) {
            selections.add(
                    qualify(ShortcutEdge.TABLE_NAME, ShortcutEdge.FIELD_ID) + isIn(numFieldIds));
            for (int i = 0; i < numFieldIds; i++) {
                selectionArgs[argIndex++] = fieldIds.valueAt(i);
            }
        }

        StringBuilder query = new StringBuilder(CoupledEdge.SHORTCUT_TO_CONTACT_TABLE);
        if (!selections.isEmpty()) {
            query.append(" WHERE ").append(TextUtils.join(" OR ", selections));
        }
        return queryCoupledEdges(db, query.toString(), selectionArgs);
    }

    /* package */ static ArraySet<CoupledEdge> getShortcutAppEdges(
            @NonNull SQLiteDatabase db, @NonNull ArraySet<String> appPackages) {
        String query =
                CoupledEdge.SHORTCUT_TO_APP_TABLE
                        + " WHERE "
                        + AppPackage.NAME
                        + isIn(appPackages.size());
        return queryCoupledEdges(db, query, appPackages.toArray(new String[0]));
    }

    private static ArraySet<CoupledEdge> queryCoupledEdges(
            @NonNull SQLiteDatabase db, @NonNull String query, @NonNull String[] selectionArgs) {
        ArraySet<CoupledEdge> edges = new ArraySet<>();
        try (Cursor cursor = db.rawQuery(query, selectionArgs.length > 0 ? selectionArgs : null)) {
            int contactIdIdx = cursor.getColumnIndexOrThrow(ContactEdge.CONTACT_ID);
            int fieldTypeIdx = cursor.getColumnIndexOrThrow(ContactEdge.FIELD_TYPE);
            int fieldIdIdx = cursor.getColumnIndexOrThrow(ContactEdge.FIELD_ID);
            int shortcutIdIdx = cursor.getColumnIndexOrThrow(ShortcutEdge.SHORTCUT_ID);
            int appPkgNameIdx = cursor.getColumnIndexOrThrow(AppPackage.NAME);
            while (cursor.moveToNext()) {
                Long contactId = cursor.isNull(contactIdIdx) ? null : cursor.getLong(contactIdIdx);
                Integer fieldType =
                        cursor.isNull(fieldTypeIdx) ? null : cursor.getInt(fieldTypeIdx);
                String fieldId = cursor.getString(fieldIdIdx);
                String shortcutId = cursor.getString(shortcutIdIdx);
                String appPkgName = cursor.getString(appPkgNameIdx);
                edges.add(new CoupledEdge(contactId, fieldType, fieldId, shortcutId, appPkgName));
            }
        }
        return edges;
    }

    private static <T> LongSparseArray<T> rekeyByAppPackageId(
            @NonNull SQLiteDatabase db,
            @NonNull ArrayMap<String, T> appPackageToValue,
            boolean insertIfAbsent) {
        int numAppPackages = appPackageToValue.size();
        String[] appPkgArgs = new String[numAppPackages];
        for (int i = 0; i < numAppPackages; i++) {
            appPkgArgs[i] = appPackageToValue.keyAt(i);
        }
        ArrayMap<String, Long> existingAppPkgToId = new ArrayMap<>();
        try (Cursor cursor = getAppPackageIds(db, APP_PACKAGE_PROJECTION, appPkgArgs)) {
            int nameIdx = cursor.getColumnIndexOrThrow(AppPackage.NAME);
            int idIdx = cursor.getColumnIndexOrThrow(AppPackage._ID);
            while (cursor.moveToNext()) {
                String appPkgName = cursor.getString(nameIdx);
                Long appPkgId = cursor.isNull(idIdx) ? null : cursor.getLong(idIdx);
                if (appPkgName != null && appPkgId != null && appPkgId >= 0) {
                    existingAppPkgToId.put(appPkgName, appPkgId);
                }
            }
        }
        LongSparseArray<T> appPkgIdToValue = new LongSparseArray<>();
        for (int i = 0; i < numAppPackages; i++) {
            String appPkgName = appPackageToValue.keyAt(i);
            Long appPkgId = existingAppPkgToId.get(appPkgName);
            if (appPkgId == null && insertIfAbsent) {
                ContentValues values = new ContentValues(/* size= */ 1);
                values.put(AppPackage.NAME, appPkgName);
                appPkgId = db.insert(AppPackage.TABLE_NAME, /* nullColumnHack= */ null, values);
            }
            if (appPkgId != null && appPkgId >= 0) {
                appPkgIdToValue.put(appPkgId, appPackageToValue.valueAt(i));
            }
        }
        return appPkgIdToValue;
    }

    private static Cursor getAppPackageIds(
            @NonNull SQLiteDatabase db,
            @NonNull String[] projection,
            @NonNull String[] appPackages) {
        String selection = AppPackage.NAME + isIn(appPackages.length);
        return db.query(
                AppPackage.TABLE_NAME,
                projection,
                selection,
                appPackages,
                /* groupBy= */ null,
                /* having= */ null,
                /* orderBy= */ null);
    }

    private static String isShortcutIdIn(@NonNull String appPackageColumn, int numShortcutIds) {
        return TextUtils.formatSimple(
                "(%s = ? AND %s)",
                appPackageColumn, ShortcutEdge.SHORTCUT_ID + isIn(numShortcutIds));
    }

    private static String isIn(int collectionSize) {
        return TextUtils.formatSimple(
                " IN (%s)", TextUtils.join(",", Collections.nCopies(collectionSize, "?")));
    }
}
