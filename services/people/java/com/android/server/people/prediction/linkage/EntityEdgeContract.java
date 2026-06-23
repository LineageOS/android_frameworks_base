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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.provider.BaseColumns;
import android.text.TextUtils;

import java.util.List;

/**
 * Contract for the database that stores the edges between contact/shortcut {@link
 * android.app.people.EntityId}s and field {@link android.app.people.EntityId}s.
 */
/* package */ final class EntityEdgeContract {
    private static final String FIELD_ID_NAME = "field_id";

    private static String intColumn(String columnName) {
        return columnName + " INTEGER NOT NULL";
    }

    private static String textColumn(String columnName) {
        return columnName + " TEXT NOT NULL";
    }

    private static String getCreateTableSql(
            @NonNull String tableName, @NonNull String idColumn, @NonNull String... columns) {
        return TextUtils.formatSimple(
                "CREATE TABLE IF NOT EXISTS %s (%s PRIMARY KEY AUTOINCREMENT, %s)",
                tableName, intColumn(idColumn), TextUtils.join(", ", columns));
    }

    private static String getDropTableSql(@NonNull String tableName) {
        return TextUtils.formatSimple("DROP TABLE IF EXISTS %s", tableName);
    }

    private static String getCreateIndexSql(
            @NonNull String indexName, @NonNull String tableName, @NonNull String... columns) {
        return TextUtils.formatSimple(
                "CREATE INDEX IF NOT EXISTS %s ON %s (%s)",
                indexName, tableName, TextUtils.join(", ", columns));
    }

    /** Table schema for contact edges. */
    /* package */ static final class ContactEdge implements BaseColumns {
        /* package */ static final String TABLE_NAME = "contact_edge";

        /**
         * The name of the column for the contact ID.
         *
         * <p>Column value type: INTEGER.
         */
        /* package */ static final String CONTACT_ID = "contact_id";

        /**
         * The name of the column for the field type, i.e. {@link
         * android.app.people.EntityId#TYPE_NAME}, {@link
         * android.app.people.EntityId#TYPE_EMAIL_ADDRESS} and {@link
         * android.app.people.EntityId#TYPE_PHONE_NUMBER}.
         *
         * <p>Column value type: INTEGER.
         */
        /* package */ static final String FIELD_TYPE = "field_type";

        /**
         * The name of the column for the field ID.
         *
         * <p>Column value type: TEXT.
         */
        /* package */ static final String FIELD_ID = FIELD_ID_NAME;

        /** The SQL statement to create the table. */
        /* package */ static final String SQL_CREATE_TABLE =
                getCreateTableSql(
                        TABLE_NAME,
                        _ID,
                        intColumn(CONTACT_ID),
                        intColumn(FIELD_TYPE),
                        textColumn(FIELD_ID));

        /** The SQL statement to drop the table. */
        /* package */ static final String SQL_DROP_TABLE = getDropTableSql(TABLE_NAME);

        /* package */ static final List<String> SQL_CREATE_INDICES =
                List.of(
                        getCreateIndexSql("cedge_contactid_idx", TABLE_NAME, CONTACT_ID),
                        getCreateIndexSql("cedge_fieldid_idx", TABLE_NAME, FIELD_ID));

        private ContactEdge() {}
    }

    /** Table schema for shortcut edges. */
    /* package */ static final class ShortcutEdge implements BaseColumns {
        /* package */ static final String TABLE_NAME = "shortcut_edge";

        /**
         * The name of the column for the app package ID. It is to be joined with {@link
         * AppPackage#_ID} to get the app package name.
         *
         * <p>Column value type: INTEGER.
         */
        /* package */ static final String APP_PACKAGE_ID = "app_pkg_id";

        /**
         * The name of the column for the shortcut ID.
         *
         * <p>Column value type: TEXT.
         */
        /* package */ static final String SHORTCUT_ID = "shortcut_id";

        /**
         * The name of the column for the field ID. Joinable with {@link ContactEdge#FIELD_ID}.
         *
         * <p>Column value type: TEXT.
         */
        /* package */ static final String FIELD_ID = FIELD_ID_NAME;

        /** The SQL statement to create the table. */
        /* package */ static final String SQL_CREATE_TABLE =
                getCreateTableSql(
                        TABLE_NAME,
                        _ID,
                        intColumn(APP_PACKAGE_ID),
                        textColumn(SHORTCUT_ID),
                        textColumn(FIELD_ID));

        /** The SQL statement to drop the table. */
        /* package */ static final String SQL_DROP_TABLE = getDropTableSql(TABLE_NAME);

        /* package */ static final List<String> SQL_CREATE_INDICES =
                List.of(
                        getCreateIndexSql(
                                "sedge_shortcutid_idx", TABLE_NAME, APP_PACKAGE_ID, SHORTCUT_ID),
                        getCreateIndexSql("sedge_fieldid_idx", TABLE_NAME, FIELD_ID));

        private ShortcutEdge() {}
    }

    /** Table schema for app package names. */
    /* package */ static final class AppPackage implements BaseColumns {
        /* package */ static final String TABLE_NAME = "app_package";

        /**
         * The name of the column for app package names.
         *
         * <p>Column value type: TEXT.
         */
        /* package */ static final String NAME = "app_pkg_name";

        /** The SQL statement to create the table. */
        /* package */ static final String SQL_CREATE_TABLE =
                getCreateTableSql(TABLE_NAME, _ID, textColumn(NAME) + " UNIQUE");

        /** The SQL statement to drop the table. */
        /* package */ static final String SQL_DROP_TABLE = getDropTableSql(TABLE_NAME);

        private AppPackage() {}
    }

    /** Schema of the view joined from the contact edge table and the shortcut edge table. */
    /* package */ static final record CoupledEdge(
            @Nullable Long contactId,
            @Nullable Integer fieldType,
            @Nullable String fieldId,
            @Nullable String shortcutId,
            @Nullable String appPackageName) {

        /**
         * The SQL statement to query the linkage between contact and shortcut edges,
         * left-outer-joined on field ID.
         */
        /* package */ static final String CONTACT_TO_SHORTCUT_TABLE =
                joinedView(ContactEdge.TABLE_NAME, ShortcutEdge.TABLE_NAME);

        /**
         * The SQL statement to query the linkage between shortcut and contact edges,
         * left-outer-joined on field ID.
         */
        /* package */ static final String SHORTCUT_TO_CONTACT_TABLE =
                joinedView(ShortcutEdge.TABLE_NAME, ContactEdge.TABLE_NAME);

        /** The SQL statement to query the linkage between shortcut ids and app packages. */
        /* package */ static final String SHORTCUT_TO_APP_TABLE =
                "SELECT "
                        + String.join(
                                ",",
                                "NULL AS " + ContactEdge.CONTACT_ID,
                                "NULL AS " + ContactEdge.FIELD_TYPE,
                                "NULL AS " + FIELD_ID_NAME,
                                alias(ShortcutEdge.TABLE_NAME, ShortcutEdge.SHORTCUT_ID),
                                alias(AppPackage.TABLE_NAME, AppPackage.NAME))
                        + " FROM "
                        + ShortcutEdge.TABLE_NAME
                        + TextUtils.formatSimple(
                                " INNER JOIN %s ON %s = %s",
                                AppPackage.TABLE_NAME,
                                qualify(ShortcutEdge.TABLE_NAME, ShortcutEdge.APP_PACKAGE_ID),
                                qualify(AppPackage.TABLE_NAME, AppPackage._ID));

        private static String joinedView(@NonNull String leftTable, @NonNull String rightTable) {
            return "SELECT "
                    + String.join(
                            ",",
                            alias(ContactEdge.TABLE_NAME, ContactEdge.CONTACT_ID),
                            alias(ContactEdge.TABLE_NAME, ContactEdge.FIELD_TYPE),
                            alias(leftTable, FIELD_ID_NAME),
                            alias(ShortcutEdge.TABLE_NAME, ShortcutEdge.SHORTCUT_ID),
                            alias(AppPackage.TABLE_NAME, AppPackage.NAME))
                    + " FROM "
                    + leftTable
                    + TextUtils.formatSimple(
                            " LEFT OUTER JOIN %s ON %s = %s",
                            rightTable,
                            qualify(leftTable, FIELD_ID_NAME),
                            qualify(rightTable, FIELD_ID_NAME))
                    + TextUtils.formatSimple(
                            " LEFT OUTER JOIN %s ON %s = %s",
                            AppPackage.TABLE_NAME,
                            qualify(ShortcutEdge.TABLE_NAME, ShortcutEdge.APP_PACKAGE_ID),
                            qualify(AppPackage.TABLE_NAME, AppPackage._ID));
        }
    }

    /**
     * Assembles the fully-qualified name of a table column.
     *
     * @param tableName The name of the table.
     * @param columnName The name of the column.
     * @return The fully-qualified column name.
     */
    @NonNull
    /* package */ static String qualify(@NonNull String tableName, @NonNull String columnName) {
        return TextUtils.formatSimple("%s.%s", tableName, columnName);
    }

    @NonNull
    private static String alias(@NonNull String tableName, @NonNull String columnName) {
        return TextUtils.formatSimple("%s.%s AS %s", tableName, columnName, columnName);
    }

    private EntityEdgeContract() {}
}
