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

import static com.android.server.people.prediction.linkage.TestDatabase.APP_PACKAGE_TABLE;
import static com.android.server.people.prediction.linkage.TestDatabase.CONTACT_EDGE_TABLE;
import static com.android.server.people.prediction.linkage.TestDatabase.SHORTCUT_EDGE_TABLE;
import static com.android.server.people.prediction.linkage.TestDatabase.CEDGE_CONTACT_ID_IDX;
import static com.android.server.people.prediction.linkage.TestDatabase.CEDGE_FIELD_ID_IDX;
import static com.android.server.people.prediction.linkage.TestDatabase.SEDGE_SHORTCUT_ID_IDX;
import static com.android.server.people.prediction.linkage.TestDatabase.SEDGE_FIELD_ID_IDX;
import static com.google.common.truth.Truth.assertThat;

import android.app.ActivityThread;
import android.app.people.EntityId;
import android.app.people.flags.Flags;
import android.content.ContentValues;
import android.content.Context;
import android.os.UserHandle;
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
public final class EntityEdgeDbHelperTest {

    private static final String DB_PATH_TMPL = "/data/system_ce/%d/pwm_entity_edge.db";

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private Context mSystemContext;
    private TestDatabase mDb;

    @Before
    public void setUp() {
        mSystemContext = ActivityThread.currentSystemContext();
        mDb = new TestDatabase();
    }

    @After
    public void tearDown() {
        mDb.close();
    }

    @Test
    public void testGetDatabasePath_primaryUser() throws Exception {
        EntityEdgeDbHelper helper = new EntityEdgeDbHelper(mSystemContext);
        assertThat(helper.getDatabaseName())
                .isEqualTo(String.format(DB_PATH_TMPL, UserHandle.USER_SYSTEM));
    }

    @Test
    public void testGetDatabasePath_secondaryUser() throws Exception {
        int userId = 10;
        Context context = mSystemContext.createContextAsUser(UserHandle.of(userId), /* flags= */ 0);

        EntityEdgeDbHelper helper = new EntityEdgeDbHelper(context);
        assertThat(helper.getDatabaseName()).isEqualTo(String.format(DB_PATH_TMPL, userId));
    }

    @Test
    public void testOnCreate() {
        EntityEdgeDbHelper helper = new EntityEdgeDbHelper(mSystemContext);
        helper.onCreate(mDb.get());

        // Verify tables exist
        assertThat(mDb.hasTable(APP_PACKAGE_TABLE)).isTrue();
        assertThat(mDb.hasTable(CONTACT_EDGE_TABLE)).isTrue();
        assertThat(mDb.hasTable(SHORTCUT_EDGE_TABLE)).isTrue();

        // Verify indices exist
        assertThat(mDb.hasIndex(CONTACT_EDGE_TABLE, CEDGE_CONTACT_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(CONTACT_EDGE_TABLE, CEDGE_FIELD_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(SHORTCUT_EDGE_TABLE, SEDGE_SHORTCUT_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(SHORTCUT_EDGE_TABLE, SEDGE_FIELD_ID_IDX)).isTrue();
    }

    @Test
    public void testOnUpgrade() {
        EntityEdgeDbHelper helper = new EntityEdgeDbHelper(mSystemContext);
        helper.onCreate(mDb.get());

        // Insert some test data into the tables
        ContentValues appPackageValues = new ContentValues();
        appPackageValues.put(AppPackage.NAME, "com.test.app");
        long appPackageId = mDb.get().insert(APP_PACKAGE_TABLE, null, appPackageValues);
        assertThat(appPackageId).isGreaterThan(-1);

        ContentValues contactEdgeValues = new ContentValues();
        contactEdgeValues.put(ContactEdge.CONTACT_ID, 123);
        contactEdgeValues.put(ContactEdge.FIELD_TYPE, EntityId.TYPE_PHONE_NUMBER);
        contactEdgeValues.put(ContactEdge.FIELD_ID, "6505551212");
        long contactEdgeId = mDb.get().insert(CONTACT_EDGE_TABLE, null, contactEdgeValues);
        assertThat(contactEdgeId).isGreaterThan(-1);

        ContentValues shortcutEdgeValues = new ContentValues();
        shortcutEdgeValues.put(ShortcutEdge.APP_PACKAGE_ID, (int) appPackageId);
        shortcutEdgeValues.put(ShortcutEdge.SHORTCUT_ID, "shortcut_1");
        shortcutEdgeValues.put(ShortcutEdge.FIELD_ID, "user1@gmail.com");
        long shortcutEdgeId = mDb.get().insert(SHORTCUT_EDGE_TABLE, null, shortcutEdgeValues);
        assertThat(shortcutEdgeId).isGreaterThan(-1);

        assertThat(mDb.queryAll(APP_PACKAGE_TABLE).getCount()).isEqualTo(1);
        assertThat(mDb.queryAll(CONTACT_EDGE_TABLE).getCount()).isEqualTo(1);
        assertThat(mDb.queryAll(SHORTCUT_EDGE_TABLE).getCount()).isEqualTo(1);

        // Upgrade the database
        helper.onUpgrade(mDb.get(), 1, 2);

        // Verify tables and indices still exist
        assertThat(mDb.hasTable(APP_PACKAGE_TABLE)).isTrue();
        assertThat(mDb.hasTable(CONTACT_EDGE_TABLE)).isTrue();
        assertThat(mDb.hasTable(SHORTCUT_EDGE_TABLE)).isTrue();
        assertThat(mDb.hasIndex(CONTACT_EDGE_TABLE, CEDGE_CONTACT_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(CONTACT_EDGE_TABLE, CEDGE_FIELD_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(SHORTCUT_EDGE_TABLE, SEDGE_SHORTCUT_ID_IDX)).isTrue();
        assertThat(mDb.hasIndex(SHORTCUT_EDGE_TABLE, SEDGE_FIELD_ID_IDX)).isTrue();

        // Verify all tables are empty after upgrade (dropped and recreated)
        assertThat(mDb.queryAll(APP_PACKAGE_TABLE).getCount()).isEqualTo(0);
        assertThat(mDb.queryAll(CONTACT_EDGE_TABLE).getCount()).isEqualTo(0);
        assertThat(mDb.queryAll(SHORTCUT_EDGE_TABLE).getCount()).isEqualTo(0);
    }
}
