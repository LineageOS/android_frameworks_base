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

package com.android.server.security.keychain;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.security.KeyChainManager;
import android.util.IntArray;
import android.util.LongArray;
import android.util.Slog;

import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * Persistent storage for KeyChainSystemService using SQLite.
 * Stores key grants and other keypair metadata.
 */
public class KeyChainStorage {
    private static final String TAG = "KeyChainStorage";
    private static final String DATABASE_NAME = "keychain.db";
    private static final int DATABASE_VERSION = 1;

    private static final String TABLE_GRANTS = "grants";
    private static final String COL_KEY_ID = "key_id";
    private static final String COL_ALIAS = "alias";
    private static final String COL_ALIAS_SCOPE = "alias_scope";
    private static final String COL_USER_ID = "userId";
    private static final String COL_GRANTEE_UID = "grantee_uid";

    private static final String TABLE_METADATA = "metadata";
    private static final String COL_USER_SELECTABLE = "user_selectable";
    private static final String COL_INSTALLER_PACKAGE = "installer_package";
    private static final String COL_INSTALLER_USER_ID = "installer_user_id";

    private final DbHelper mDbHelper;

    /**
     * Constructor.
     */
    public KeyChainStorage(Context context) {
        this(context, DATABASE_NAME);
    }

    // Package-private for testing
    KeyChainStorage(Context context, String databaseName) {
        mDbHelper = new DbHelper(context, databaseName);
    }

    private static class DbHelper extends SQLiteOpenHelper {
        DbHelper(Context context, String name) {
            super(context, name, null, DATABASE_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE " + TABLE_GRANTS + " ("
                    + COL_ALIAS + " TEXT NOT NULL, "
                    + COL_ALIAS_SCOPE + " INTEGER NOT NULL, "
                    + COL_USER_ID + " INTEGER NOT NULL, "
                    + COL_GRANTEE_UID + " INTEGER NOT NULL, "
                    + COL_KEY_ID + " INTEGER, "
                    + "UNIQUE (" + COL_ALIAS + ", " + COL_ALIAS_SCOPE + ", "
                    + COL_USER_ID + ", " + COL_GRANTEE_UID + ")"
                    + ")");
            db.execSQL("CREATE TABLE " + TABLE_METADATA + " ("
                    + COL_ALIAS + " TEXT NOT NULL, "
                    + COL_ALIAS_SCOPE + " INTEGER NOT NULL, "
                    + COL_USER_ID + " INTEGER NOT NULL, "
                    + COL_USER_SELECTABLE + " INTEGER NOT NULL, "
                    + COL_INSTALLER_PACKAGE + " TEXT, "
                    + COL_INSTALLER_USER_ID + " INTEGER, "
                    + "PRIMARY KEY (" + COL_ALIAS + ", " + COL_ALIAS_SCOPE + ", "
                    + COL_USER_ID + ")"
                    + ")");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            // No-op for version 1
        }
    }

    /**
     * Sets a grant in the database. Calling this method with the same parameters
     * is an idempotent operation.
     *
     * @param keyPairAlias The key pair alias.
     * @param granteeUid The UID of the grantee.
     * @param granted Whether the grant is allowed or revoked.
     * @return {@code true} on success.
     */
    public boolean setGrant(@NonNull KeyPairAlias keyPairAlias, int granteeUid, boolean granted) {
        SQLiteDatabase db = mDbHelper.getWritableDatabase();
        if (granted) {
            if (hasGrant(keyPairAlias, granteeUid)) {
                return true;
            }
            ContentValues values = new ContentValues();
            values.put(COL_ALIAS, keyPairAlias.alias);
            values.put(COL_ALIAS_SCOPE, keyPairAlias.scope);
            values.put(COL_USER_ID, keyPairAlias.userId);
            values.put(COL_GRANTEE_UID, granteeUid);
            long rowId = db.insertWithOnConflict(
                    TABLE_GRANTS, null, values, SQLiteDatabase.CONFLICT_IGNORE);
            return rowId != -1;
        } else {
            db.delete(TABLE_GRANTS,
                    COL_ALIAS + "=? AND " + COL_ALIAS_SCOPE + "=? AND "
                            + COL_USER_ID + "=? AND " + COL_GRANTEE_UID + "=?",
                    new String[]{keyPairAlias.alias, String.valueOf(keyPairAlias.scope),
                            String.valueOf(keyPairAlias.userId), String.valueOf(granteeUid)});
            return true;
        }
    }

    /**
     * Checks if a grant exists in the database.
     *
     * @param keyPairAlias The key pair alias.
     * @param granteeUid The UID of the grantee.
     * @return {@code true} if the grant exists.
     */
    public boolean hasGrant(@NonNull KeyPairAlias keyPairAlias, int granteeUid) {
        SQLiteDatabase db = mDbHelper.getReadableDatabase();
        try (Cursor cursor = db.query(TABLE_GRANTS,
                new String[]{COL_ALIAS},
                COL_ALIAS + "=? AND " + COL_ALIAS_SCOPE + "=? AND "
                        + COL_USER_ID + "=? AND " + COL_GRANTEE_UID + "=?",
                new String[]{keyPairAlias.alias, String.valueOf(keyPairAlias.scope),
                        String.valueOf(keyPairAlias.userId), String.valueOf(granteeUid)},
                null, null, null)) {
            return cursor.getCount() > 0;
        }
    }

    /**
     * Retrieves all UIDs that have been granted access to the specified key pair.
     *
     * @param keyPairAlias The key pair alias.
     * @return An array of grantee UIDs.
     */
    public int[] getGranteeUids(@NonNull KeyPairAlias keyPairAlias) {
        SQLiteDatabase db = mDbHelper.getReadableDatabase();
        IntArray uids = new IntArray();
        try (Cursor cursor =
                db.query(
                        TABLE_GRANTS,
                        new String[] {COL_GRANTEE_UID},
                        COL_ALIAS + "=? AND " + COL_ALIAS_SCOPE + "=? AND " + COL_USER_ID + "=?",
                        new String[] {
                            keyPairAlias.alias,
                            String.valueOf(keyPairAlias.scope),
                            String.valueOf(keyPairAlias.userId)
                        },
                        null,
                        null,
                        null)) {
            while (cursor.moveToNext()) {
                uids.add(cursor.getInt(0));
            }
        }
        return uids.toArray();
    }

    /**
     * Retrieves the list of key aliases granted to the specified UID within the given scope.
     *
     * @param granteeUid The UID of the grantee.
     * @param scope The scope of the key pair ({@link KeyChainManager#KEYPAIR_SCOPE_USER} or
     *              {@link KeyChainManager#KEYPAIR_SCOPE_DEVICE}).
     * @param userId The user ID of the grantee (relevant for
     *               {@link KeyChainManager#KEYPAIR_SCOPE_USER}).
     * @return A list of granted key aliases.
     */
    public List<String> getGrantedKeyPairAliases(int granteeUid, int scope, int userId) {
        SQLiteDatabase db = mDbHelper.getReadableDatabase();
        List<String> result = new ArrayList<>();
        String selection;
        String[] selectionArgs;
        if (scope == KeyChainManager.KEYPAIR_SCOPE_DEVICE) {
            selection = COL_GRANTEE_UID + "=? AND " + COL_ALIAS_SCOPE + "=?";
            selectionArgs = new String[]{String.valueOf(granteeUid), String.valueOf(scope)};
        } else {
            selection = COL_GRANTEE_UID + "=? AND " + COL_ALIAS_SCOPE + "=? AND "
                    + COL_USER_ID + "=?";
            selectionArgs = new String[]{String.valueOf(granteeUid), String.valueOf(scope),
                    String.valueOf(userId)};
        }
        try (Cursor cursor = db.query(TABLE_GRANTS,
                new String[]{COL_ALIAS},
                selection, selectionArgs, null, null, null)) {
            while (cursor.moveToNext()) {
                result.add(cursor.getString(0));
            }
        } catch (Exception e) {
            Slog.e(TAG, "Error querying granted key pairs for UID "
                    + granteeUid + ", scope " + scope, e);
        }
        return result;
    }

    /**
     * Retrieves the key ID of the granted key.
     *
     * @param keyPairAlias The key pair alias.
     * @param granteeUid The UID of the grantee.
     * @return The key ID of the granted key, or {@code 0} if the grant does not exist.
     */
    public long getGrantKeyId(@NonNull KeyPairAlias keyPairAlias, int granteeUid) {
        SQLiteDatabase db = mDbHelper.getReadableDatabase();
        try (Cursor cursor = db.query(TABLE_GRANTS,
                new String[]{COL_KEY_ID},
                COL_ALIAS + "=? AND " + COL_ALIAS_SCOPE + "=? AND "
                        + COL_USER_ID + "=? AND " + COL_GRANTEE_UID + "=?",
                new String[]{keyPairAlias.alias, String.valueOf(keyPairAlias.scope),
                        String.valueOf(keyPairAlias.userId), String.valueOf(granteeUid)},
                null, null, null)) {
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getLong(0);
            }
        }
        return 0;
    }

    /**
     * Sets the key ID for a grant in the database.
     *
     * @param keyPairAlias The key pair alias.
     * @param granteeUid The UID of the grantee.
     * @param keyId The key ID to associate with the grant.
     * @return {@code true} on success.
     */
    public boolean setGrantKeyId(@NonNull KeyPairAlias keyPairAlias, int granteeUid, long keyId) {
        SQLiteDatabase db = mDbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_KEY_ID, keyId);
        int rows = db.update(TABLE_GRANTS, values,
                COL_ALIAS + "=? AND " + COL_ALIAS_SCOPE + "=? AND "
                        + COL_USER_ID + "=? AND " + COL_GRANTEE_UID + "=?",
                new String[]{keyPairAlias.alias, String.valueOf(keyPairAlias.scope),
                        String.valueOf(keyPairAlias.userId), String.valueOf(granteeUid)});
        if (rows > 0) {
            return true;
        }
        values.put(COL_ALIAS, keyPairAlias.alias);
        values.put(COL_ALIAS_SCOPE, keyPairAlias.scope);
        values.put(COL_USER_ID, keyPairAlias.userId);
        values.put(COL_GRANTEE_UID, granteeUid);
        long rowId = db.insertWithOnConflict(
                TABLE_GRANTS, null, values, SQLiteDatabase.CONFLICT_IGNORE);
        return rowId != -1;
    }

    /**
     * Remove all grants for a specific key.
     *
     * @param keyPairAlias The key pair alias.
     * @return A list of key IDs whose grants were removed.
     */
    public LongArray removeGrantsForKey(@NonNull KeyPairAlias keyPairAlias) {
        SQLiteDatabase db = mDbHelper.getWritableDatabase();
        LongArray removedIds = new LongArray();
        String selection = COL_ALIAS + "=? AND " + COL_ALIAS_SCOPE + "=? AND " + COL_USER_ID + "=?";
        String[] selectionArgs = new String[]{keyPairAlias.alias, String.valueOf(keyPairAlias.scope),
                String.valueOf(keyPairAlias.userId)};
        try (Cursor cursor = db.query(TABLE_GRANTS, new String[]{COL_KEY_ID},
                selection, selectionArgs, null, null, null)) {
            while (cursor.moveToNext()) {
                removedIds.add(cursor.getLong(0));
            }
        }
        db.delete(TABLE_GRANTS, selection, selectionArgs);
        return removedIds;
    }

    /**
     * Clean up grants for a specific user.
     *
     * @param userId The ID of the user to clean up.
     * @return A list of key IDs whose grants were removed.
     */
    public LongArray cleanGrantsForUser(int userId) {
        SQLiteDatabase db = mDbHelper.getWritableDatabase();
        LongArray removedIds = new LongArray();
        String selection = COL_USER_ID + "=?";
        String[] selectionArgs = new String[]{String.valueOf(userId)};
        try (Cursor cursor = db.query(TABLE_GRANTS, new String[]{COL_KEY_ID},
                selection, selectionArgs, null, null, null)) {
            while (cursor.moveToNext()) {
                removedIds.add(cursor.getLong(0));
            }
        }
        db.delete(TABLE_GRANTS, selection, selectionArgs);
        return removedIds;
    }

    /**
     * Saves keypair metadata (installer info) to the database.
     *
     * @param keyPairAlias The key pair alias.
     * @param installerPackage The package name of the installer.
     * @param installerUserId The user ID of the installer.
     * @return {@code true} on success.
     */
    public boolean saveKeyPair(
            @NonNull KeyPairAlias keyPairAlias,
            @Nullable String installerPackage,
            @Nullable Integer installerUserId) {
        SQLiteDatabase db = mDbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_ALIAS, keyPairAlias.alias);
        values.put(COL_ALIAS_SCOPE, keyPairAlias.scope);
        values.put(COL_USER_ID, keyPairAlias.userId);
        values.put(COL_USER_SELECTABLE, 0); // Default to false
        if (installerPackage != null) {
            values.put(COL_INSTALLER_PACKAGE, installerPackage);
            values.put(COL_INSTALLER_USER_ID, installerUserId);
        } else {
            values.putNull(COL_INSTALLER_PACKAGE);
            values.putNull(COL_INSTALLER_USER_ID);
        }
        long rowId = db.insertWithOnConflict(
                TABLE_METADATA, null, values, SQLiteDatabase.CONFLICT_REPLACE);
        return rowId != -1;
    }

    /**
     * Updates the user selectability of a keypair.
     *
     * @param keyPairAlias The key pair alias.
     * @param userSelectable Whether the key pair is user-selectable.
     * @return {@code true} on success.
     */
    public boolean setUserSelectability(
            @NonNull KeyPairAlias keyPairAlias, boolean userSelectable) {
        SQLiteDatabase db = mDbHelper.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put(COL_USER_SELECTABLE, userSelectable ? 1 : 0);
        int rows = db.update(TABLE_METADATA, values,
                COL_ALIAS + "=? AND " + COL_ALIAS_SCOPE + "=? AND " + COL_USER_ID + "=?",
                new String[]{keyPairAlias.alias, String.valueOf(keyPairAlias.scope),
                        String.valueOf(keyPairAlias.userId)});
        return rows > 0;
    }

    /**
     * Retrieves the installer package name for a keypair.
     */
    @Nullable
    public String getInstallerPackage(@NonNull KeyPairAlias keyPairAlias) {
        SQLiteDatabase db = mDbHelper.getReadableDatabase();
        try (Cursor cursor = db.query(TABLE_METADATA, new String[]{COL_INSTALLER_PACKAGE},
                COL_ALIAS + "=? AND " + COL_ALIAS_SCOPE + "=? AND " + COL_USER_ID + "=?",
                new String[]{keyPairAlias.alias, String.valueOf(keyPairAlias.scope),
                        String.valueOf(keyPairAlias.userId)},
                null, null, null)) {
            if (cursor.moveToFirst()) {
                return cursor.getString(0);
            }
        }
        return null;
    }

    /**
     * Retrieves the installer user ID for a keypair.
     */
    @Nullable
    public Integer getInstallerUserId(@NonNull KeyPairAlias keyPairAlias) {
        SQLiteDatabase db = mDbHelper.getReadableDatabase();
        try (Cursor cursor = db.query(TABLE_METADATA, new String[]{COL_INSTALLER_USER_ID},
                COL_ALIAS + "=? AND " + COL_ALIAS_SCOPE + "=? AND " + COL_USER_ID + "=?",
                new String[]{keyPairAlias.alias, String.valueOf(keyPairAlias.scope),
                        String.valueOf(keyPairAlias.userId)},
                null, null, null)) {
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getInt(0);
            }
        }
        return null;
    }

    /**
     * Checks if a keypair is user-selectable. Defaults to false if not found.
     */
    public boolean isUserSelectable(@NonNull KeyPairAlias keyPairAlias) {
        SQLiteDatabase db = mDbHelper.getReadableDatabase();
        try (Cursor cursor = db.query(TABLE_METADATA, new String[]{COL_USER_SELECTABLE},
                COL_ALIAS + "=? AND " + COL_ALIAS_SCOPE + "=? AND " + COL_USER_ID + "=?",
                new String[]{keyPairAlias.alias, String.valueOf(keyPairAlias.scope),
                        String.valueOf(keyPairAlias.userId)},
                null, null, null)) {
            if (cursor.moveToFirst()) {
                return cursor.getInt(0) == 1;
            }
        }
        return false; // Default to false if not found
    }

    /**
     * Removes metadata for a specific key.
     *
     * @param keyPairAlias The key pair alias.
     * @return {@code true} if any metadata was removed.
     */
    public boolean removeMetadata(@NonNull KeyPairAlias keyPairAlias) {
        SQLiteDatabase db = mDbHelper.getWritableDatabase();
        int rows = db.delete(TABLE_METADATA,
                COL_ALIAS + "=? AND " + COL_ALIAS_SCOPE + "=? AND " + COL_USER_ID + "=?",
                new String[]{keyPairAlias.alias, String.valueOf(keyPairAlias.scope),
                        String.valueOf(keyPairAlias.userId)});
        return rows > 0;
    }

    /**
     * Clean up metadata for a specific user.
     *
     * @param userId The ID of the user to clean up.
     * @return {@code true} if any metadata was removed.
     */
    public boolean cleanMetadataForUser(int userId) {
        SQLiteDatabase db = mDbHelper.getWritableDatabase();
        int rows = db.delete(TABLE_METADATA, COL_USER_ID + "=?",
                new String[]{String.valueOf(userId)});
        return rows > 0;
    }

    /**
     * Dumps the state of the storage.
     */
    public void dump(PrintWriter pw) {
        pw.println("KeyChainStorage grants:");
        SQLiteDatabase db = mDbHelper.getReadableDatabase();
        try (Cursor cursor = db.query(TABLE_GRANTS, null, null, null, null, null, null)) {
            while (cursor.moveToNext()) {
                int keyIdIdx = cursor.getColumnIndexOrThrow(COL_KEY_ID);
                String keyIdStr = cursor.isNull(keyIdIdx) ? "null"
                        : String.format("0x%X", cursor.getLong(keyIdIdx));
                String alias = cursor.getString(cursor.getColumnIndexOrThrow(COL_ALIAS));
                int scope = cursor.getInt(cursor.getColumnIndexOrThrow(COL_ALIAS_SCOPE));
                int userId = cursor.getInt(cursor.getColumnIndexOrThrow(COL_USER_ID));
                int granteeUid = cursor.getInt(cursor.getColumnIndexOrThrow(COL_GRANTEE_UID));
                pw.printf("  alias=%s scope=%d userId=%d granteeUid=%d key_id=%s\n",
                        alias, scope, userId, granteeUid, keyIdStr);
            }
        } catch (Exception e) {
            pw.println("  Error dumping grants: " + e.getMessage());
        }
        pw.println("KeyChainStorage metadata:");
        try (Cursor cursor = db.query(TABLE_METADATA, null, null, null, null, null, null)) {
            while (cursor.moveToNext()) {
                String alias = cursor.getString(cursor.getColumnIndexOrThrow(COL_ALIAS));
                int scope = cursor.getInt(cursor.getColumnIndexOrThrow(COL_ALIAS_SCOPE));
                int userId = cursor.getInt(cursor.getColumnIndexOrThrow(COL_USER_ID));
                boolean selectable = cursor.getInt(
                        cursor.getColumnIndexOrThrow(COL_USER_SELECTABLE)) == 1;
                String pkg = cursor.getString(cursor.getColumnIndexOrThrow(COL_INSTALLER_PACKAGE));
                Integer installerUser = null;
                if (!cursor.isNull(cursor.getColumnIndexOrThrow(COL_INSTALLER_USER_ID))) {
                    installerUser = cursor.getInt(
                            cursor.getColumnIndexOrThrow(COL_INSTALLER_USER_ID));
                }
                pw.printf(
                        "  alias=%s scope=%d userId=%d selectable=%b installerPkg=%s "
                                + "installerUser=%s\n",
                        alias, scope, userId, selectable, pkg, installerUser);
            }
        } catch (Exception e) {
            pw.println("  Error dumping metadata: " + e.getMessage());
        }
    }
}
