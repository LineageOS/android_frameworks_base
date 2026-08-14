/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.people.prediction.linkage;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityThread;
import android.app.people.EntityId;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.LauncherApps;
import android.content.pm.LauncherApps.ShortcutQuery;
import android.content.pm.ShortcutId;
import android.content.pm.ShortcutInfo;
import android.content.pm.UserPackage;
import android.database.ContentObserver;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.location.Country;
import android.location.CountryDetector;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.UserHandle;
import android.os.test.TestLooper;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Email;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.CommonDataKinds.StructuredName;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.DeletedContacts;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.LongSparseArray;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.people.prediction.utils.Normalizer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

@SmallTest
@RunWith(AndroidJUnit4.class)
public final class EntityLinkageSyncManagerTest {

    private static final int TEST_USER_ID = 10;
    private static final long START_TIMESTAMP = 100000L;
    private static final long DEBOUNCE_DELAY_MS = 5000L;

    @Mock private Context mContext;
    @Mock private ContentProvider mMockProvider;
    @Mock private LauncherApps mLauncherApps;

    private final Map<String, List<ShortcutInfo>> mMockShortcuts = new ArrayMap<>();
    private ContentResolver mResolver;
    private EntityEdgeDbHelper mDbHelper;
    private EntityLinkageManager mLinkageManager;
    private Normalizer mNormalizer;
    private EntityLinkageSyncManager mSyncManager;

    private TestLooper mTestLooper;
    private Handler mHandler;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mResolver = ContentResolver.wrap(mMockProvider);

        // TestLooper and Handler bound to it
        mTestLooper = new TestLooper();
        mHandler = new Handler(mTestLooper.getLooper());

        Context systemContext = ActivityThread.currentSystemContext();

        // Setup SQLite in-memory helper and EntityLinkageManager
        mDbHelper = new EntityEdgeDbHelper(systemContext, /* dbPath= */ null);
        mLinkageManager = new EntityLinkageManager(mContext, mDbHelper);

        // Setup Normalizer using stubbed context
        CountryDetector mockCountryDetector = mock(CountryDetector.class);
        Country country = new Country("US", Country.COUNTRY_SOURCE_NETWORK);
        when(mockCountryDetector.detectCountry()).thenReturn(country);
        when(mContext.getSystemServiceName(CountryDetector.class))
                .thenReturn(Context.COUNTRY_DETECTOR);
        when(mContext.getSystemService(Context.COUNTRY_DETECTOR)).thenReturn(mockCountryDetector);
        mNormalizer = Normalizer.getInstance(mContext);

        when(mContext.getUserId()).thenReturn(TEST_USER_ID);
        when(mContext.getContentResolver()).thenReturn(mResolver);
        when(mContext.getPackageName()).thenReturn("com.test.app");
        when(mContext.getSystemServiceName(LauncherApps.class)).thenReturn(Context.LAUNCHER_APPS_SERVICE);
        when(mContext.getSystemService(Context.LAUNCHER_APPS_SERVICE)).thenReturn(mLauncherApps);
        when(mLauncherApps.getShortcuts(any(), any()))
                .thenAnswer(
                        invocation -> {
                            ShortcutQuery query = invocation.getArgument(0);
                            try {
                                Field pkgField = ShortcutQuery.class.getDeclaredField("mPackage");
                                pkgField.setAccessible(true);
                                String pkg = (String) pkgField.get(query);
                                return mMockShortcuts.getOrDefault(pkg, Collections.emptyList());
                            } catch (Exception e) {
                                return Collections.emptyList();
                            }
                        });

        mSyncManager =
                new EntityLinkageSyncManager(
                        mContext, mHandler, mLinkageManager, mNormalizer, START_TIMESTAMP);
    }

    @After
    public void tearDown() throws Exception {
        if (mDbHelper != null) {
            clearDatabase();
            mDbHelper.close();
        }
    }

    private void clearDatabase() {
        mDbHelper.writableTransaction(
                db -> {
                    db.delete(EntityEdgeContract.ContactEdge.TABLE_NAME, null, null);
                    db.delete(EntityEdgeContract.ShortcutEdge.TABLE_NAME, null, null);
                    db.delete(EntityEdgeContract.AppPackage.TABLE_NAME, null, null);
                    return null;
                });
    }

    @Test
    public void testContactObserver_onContactChanged() {
        // Mock data row cursor representing an updated contact
        String[] columns =
                new String[] {
                    Data.CONTACT_ID,
                    Data.DISPLAY_NAME,
                    Data.MIMETYPE,
                    Data.CONTACT_LAST_UPDATED_TIMESTAMP,
                    Phone.NUMBER,
                    Email.ADDRESS
                };
        MatrixCursor cursor = new MatrixCursor(columns);
        cursor.newRow()
                .add(Data.CONTACT_ID, 100L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
                .add(Data.CONTACT_LAST_UPDATED_TIMESTAMP, START_TIMESTAMP + 5000L);
        cursor.newRow()
                .add(Data.CONTACT_ID, 100L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                .add(Data.CONTACT_LAST_UPDATED_TIMESTAMP, START_TIMESTAMP + 5000L)
                .add(Phone.NUMBER, "650-555-1234");
        cursor.newRow()
                .add(Data.CONTACT_ID, 100L)
                .add(Data.DISPLAY_NAME, "John Doe")
                .add(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                .add(Data.CONTACT_LAST_UPDATED_TIMESTAMP, START_TIMESTAMP + 5000L)
                .add(Email.ADDRESS, "john@doe.com");

        MatrixCursor contactsCursor =
                new MatrixCursor(new String[] {ContactsContract.Contacts._ID});
        contactsCursor.newRow().add(ContactsContract.Contacts._ID, 100L);

        mockQuery(ContactsContract.Contacts.CONTENT_URI, contactsCursor);
        mockQuery(Data.CONTENT_URI, cursor);
        mockQuery(
                DeletedContacts.CONTENT_URI,
                new MatrixCursor(new String[] {DeletedContacts.CONTACT_ID}));

        // Trigger observer onChange
        getContactObserver().onChange(false, (Uri) null, TEST_USER_ID);

        // Verify it was debounced (no database write yet)
        EntityId contactEid = EntityId.contactId(100L);
        mTestLooper.dispatchAll(); // processes immediate looper tasks only

        EntityIdMapper initialMapper =
                mLinkageManager.getEntityLinkages(Set.of(contactEid), Set.of());
        assertThat(initialMapper.getTargetIds(contactEid, EntityId.TYPE_NAME)).isEmpty();

        // Move time past quiet period and flush looper
        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify that the linkages were written to the real database
        EntityIdMapper mapper = mLinkageManager.getEntityLinkages(Set.of(contactEid), Set.of());
        assertThat(mapper.getTargetIds(contactEid, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("John Doe"));
        assertThat(mapper.getTargetIds(contactEid, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(
                        EntityId.phoneNumber(
                                "+16505551234")); // Formatted to E164 by real Normalizer
        assertThat(mapper.getTargetIds(contactEid, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EntityId.emailAddress("john@doe.com"));

        // Verify Step 2 Query arguments (Selection IN clause, Args, and Sort Order)
        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(mMockProvider).query(eq(Data.CONTENT_URI), any(), bundleCaptor.capture(), any());
        Bundle bundle = bundleCaptor.getValue();
        String selection = (String) bundle.get(ContentResolver.QUERY_ARG_SQL_SELECTION);
        String[] selectionArgs =
                (String[]) bundle.get(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS);
        String sortOrder = (String) bundle.get(ContentResolver.QUERY_ARG_SQL_SORT_ORDER);

        assertThat(selection).isEqualTo("contact_id IN (100) AND display_name IS NOT NULL");
        assertThat(selectionArgs).isNull();
        assertThat(sortOrder).isEqualTo("contact_id ASC");

        // Verify timestamp advanced
        assertThat(mSyncManager.getLastQueryTimestamp()).isAtLeast(START_TIMESTAMP + 5000L);
    }

    @Test
    public void testContactObserver_batchesLargeContactUpdates() {
        // Prepare 901 contact IDs to cross the 900 batch threshold
        MatrixCursor contactsCursor =
                new MatrixCursor(new String[] {ContactsContract.Contacts._ID});
        for (long id = 1L; id <= 901L; id++) {
            contactsCursor.newRow().add(ContactsContract.Contacts._ID, id);
        }

        // Data cursor returning rows for contact 1 and contact 901
        String[] dataColumns =
                new String[] {
                    Data.CONTACT_ID, Data.DISPLAY_NAME, Data.MIMETYPE, Phone.NUMBER, Email.ADDRESS
                };
        MatrixCursor dataCursor = new MatrixCursor(dataColumns);
        dataCursor
                .newRow()
                .add(Data.CONTACT_ID, 1L)
                .add(Data.DISPLAY_NAME, "Contact One")
                .add(Data.MIMETYPE, null)
                .add(Phone.NUMBER, null)
                .add(Email.ADDRESS, null);
        dataCursor
                .newRow()
                .add(Data.CONTACT_ID, 901L)
                .add(Data.DISPLAY_NAME, "Contact 901")
                .add(Data.MIMETYPE, null)
                .add(Phone.NUMBER, null)
                .add(Email.ADDRESS, null);

        mockQuery(ContactsContract.Contacts.CONTENT_URI, contactsCursor);
        mockQuery(Data.CONTENT_URI, dataCursor);
        mockQuery(
                DeletedContacts.CONTENT_URI,
                new MatrixCursor(new String[] {DeletedContacts.CONTACT_ID}));

        // Trigger observer onChange and flush looper
        getContactObserver().onChange(false, (Uri) null, TEST_USER_ID);
        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify both batches were queried on Data.CONTENT_URI (2 batch queries)
        ArgumentCaptor<Bundle> bundleCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(mMockProvider, times(2))
                .query(eq(Data.CONTENT_URI), any(), bundleCaptor.capture(), any());
        List<Bundle> capturedBundles = bundleCaptor.getAllValues();
        String batch1Selection =
                (String) capturedBundles.get(0).get(ContentResolver.QUERY_ARG_SQL_SELECTION);
        String batch2Selection =
                (String) capturedBundles.get(1).get(ContentResolver.QUERY_ARG_SQL_SELECTION);

        assertThat(batch1Selection).startsWith("contact_id IN (1,2,");
        assertThat(batch1Selection).endsWith(",900) AND display_name IS NOT NULL");
        assertThat(batch2Selection).isEqualTo("contact_id IN (901) AND display_name IS NOT NULL");

        // Verify linkages for both batches were persisted to DB
        EntityId eid1 = EntityId.contactId(1L);
        EntityId eid901 = EntityId.contactId(901L);
        EntityIdMapper mapper = mLinkageManager.getEntityLinkages(Set.of(eid1, eid901), Set.of());
        assertThat(mapper.getTargetIds(eid1, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("Contact One"));
        assertThat(mapper.getTargetIds(eid901, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("Contact 901"));
    }

    @Test
    public void testContactObserver_onContactDeleted() {
        // Populates linkage in db first
        EntityId contactEid = EntityId.contactId(200L);
        LongSparseArray<ArraySet<EntityId>> initialUpdates = new LongSparseArray<>();
        initialUpdates.put(200L, new ArraySet<>(Set.of(EntityId.name("John Stale"))));
        mLinkageManager.updateContacts(initialUpdates);

        // Assert linkage exists initially
        EntityIdMapper mapperBefore =
                mLinkageManager.getEntityLinkages(Set.of(contactEid), Set.of());
        assertThat(mapperBefore.getTargetIds(contactEid, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("John Stale"));

        // Mock deleted contacts cursor
        String[] columns =
                new String[] {
                    DeletedContacts.CONTACT_ID, DeletedContacts.CONTACT_DELETED_TIMESTAMP
                };
        MatrixCursor cursor = new MatrixCursor(columns);
        cursor.newRow()
                .add(DeletedContacts.CONTACT_ID, 200L)
                .add(DeletedContacts.CONTACT_DELETED_TIMESTAMP, START_TIMESTAMP + 6000L);

        mockQuery(DeletedContacts.CONTENT_URI, cursor);
        mockQuery(Data.CONTENT_URI, new MatrixCursor(new String[] {Data.CONTACT_ID}));

        // Trigger observer
        getContactObserver().onChange(false, (Uri) null, TEST_USER_ID);

        // Advance time to run debounced contact sync
        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify that the linkages were deleted in the real database
        EntityIdMapper mapperAfter =
                mLinkageManager.getEntityLinkages(Set.of(contactEid), Set.of());
        assertThat(mapperAfter.getTargetIds(contactEid, EntityId.TYPE_NAME)).isEmpty();
    }

    @Test
    public void testContactObserver_noChangedContacts_skipsDataQuery() {
        mockQuery(
                ContactsContract.Contacts.CONTENT_URI,
                new MatrixCursor(new String[] {ContactsContract.Contacts._ID}));
        mockQuery(
                DeletedContacts.CONTENT_URI,
                new MatrixCursor(new String[] {DeletedContacts.CONTACT_ID}));

        getContactObserver().onChange(false, (Uri) null, TEST_USER_ID);

        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify Data.CONTENT_URI was never queried (short-circuited when Step 1 is empty)
        verify(mMockProvider, never()).query(eq(Data.CONTENT_URI), any(), any(), any());
    }

    @Test
    public void testContactObserver_ignoresDifferentUserId() {
        getContactObserver().onChange(false, (Uri) null, TEST_USER_ID + 1);

        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify no query happened on content provider (mResolver)
        verify(mMockProvider, never()).query(any(), any(), any(), any());
    }

    @Test
    public void testContactObserver_accumulatesInsertionsAndDeletesDuringDebounce() {
        // Populates linkage for Contact 1 in database first (to test deletion later)
        EntityId contact1Eid = EntityId.contactId(1L);
        LongSparseArray<ArraySet<EntityId>> initialUpdates = new LongSparseArray<>();
        initialUpdates.put(1L, new ArraySet<>(Set.of(EntityId.name("John Stale"))));
        mLinkageManager.updateContacts(initialUpdates);

        // Verify Contact 1 exists initially
        assertThat(
                        mLinkageManager
                                .getEntityLinkages(Set.of(contact1Eid), Set.of())
                                .getTargetIds(contact1Eid, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("John Stale"));

        // Setup mock cursors for the batch query execution
        // 1. Data cursor returns Contact 2 and Contact 3 (Contact 1 is deleted, so it's not here)
        String[] dataColumns =
                new String[] {
                    Data.CONTACT_ID,
                    Data.DISPLAY_NAME,
                    Data.MIMETYPE,
                    Data.CONTACT_LAST_UPDATED_TIMESTAMP,
                    Phone.NUMBER,
                    Email.ADDRESS
                };
        MatrixCursor dataCursor = new MatrixCursor(dataColumns);
        dataCursor
                .newRow()
                .add(Data.CONTACT_ID, 2L)
                .add(Data.DISPLAY_NAME, "Contact Two")
                .add(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
                .add(Data.CONTACT_LAST_UPDATED_TIMESTAMP, START_TIMESTAMP + 1000L)
                .add(Phone.NUMBER, "650-555-2222");
        dataCursor
                .newRow()
                .add(Data.CONTACT_ID, 3L)
                .add(Data.DISPLAY_NAME, "Contact Three")
                .add(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE)
                .add(Data.CONTACT_LAST_UPDATED_TIMESTAMP, START_TIMESTAMP + 2000L)
                .add(Email.ADDRESS, "three@doe.com");

        // 2. Deleted contacts cursor returns Contact 1 as deleted
        String[] deletedColumns =
                new String[] {
                    DeletedContacts.CONTACT_ID, DeletedContacts.CONTACT_DELETED_TIMESTAMP
                };
        MatrixCursor deletedCursor = new MatrixCursor(deletedColumns);
        deletedCursor
                .newRow()
                .add(DeletedContacts.CONTACT_ID, 1L)
                .add(DeletedContacts.CONTACT_DELETED_TIMESTAMP, START_TIMESTAMP + 1500L);

        // 3. Contacts cursor returns Contact 2 and Contact 3 as modified
        MatrixCursor contactsCursor =
                new MatrixCursor(new String[] {ContactsContract.Contacts._ID});
        contactsCursor.newRow().add(ContactsContract.Contacts._ID, 2L);
        contactsCursor.newRow().add(ContactsContract.Contacts._ID, 3L);

        mockQuery(ContactsContract.Contacts.CONTENT_URI, contactsCursor);
        mockQuery(Data.CONTENT_URI, dataCursor);
        mockQuery(DeletedContacts.CONTENT_URI, deletedCursor);

        // Trigger observer multiple times inside the debounce window (database activity triggers)
        getContactObserver().onChange(false, (Uri) null, TEST_USER_ID);
        mTestLooper.moveTimeForward(2000); // 2 seconds pass
        getContactObserver().onChange(false, (Uri) null, TEST_USER_ID);
        mTestLooper.moveTimeForward(4000); // 4 more seconds pass
        getContactObserver()
                .onChange(false, (Uri) null, TEST_USER_ID); // Trigger again, extends debounce

        // Verify no write happened yet (since the 5-second quiet period is reset and extended)
        mTestLooper.dispatchAll();
        assertThat(
                        mLinkageManager
                                .getEntityLinkages(Set.of(contact1Eid), Set.of())
                                .getTargetIds(contact1Eid, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("John Stale")); // Contact 1 still exists

        // Now move time past the final 5-second debounce window and execute
        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify database state has processed all operations in one batch:
        // 1. Contact 1 is deleted
        assertThat(
                        mLinkageManager
                                .getEntityLinkages(Set.of(contact1Eid), Set.of())
                                .getTargetIds(contact1Eid, EntityId.TYPE_NAME))
                .isEmpty();

        // 2. Contact 2 is added
        EntityId contact2Eid = EntityId.contactId(2L);
        EntityIdMapper mapper2 = mLinkageManager.getEntityLinkages(Set.of(contact2Eid), Set.of());
        assertThat(mapper2.getTargetIds(contact2Eid, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("Contact Two"));
        assertThat(mapper2.getTargetIds(contact2Eid, EntityId.TYPE_PHONE_NUMBER))
                .containsExactly(EntityId.phoneNumber("+16505552222"));

        // 3. Contact 3 is added
        EntityId contact3Eid = EntityId.contactId(3L);
        EntityIdMapper mapper3 = mLinkageManager.getEntityLinkages(Set.of(contact3Eid), Set.of());
        assertThat(mapper3.getTargetIds(contact3Eid, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("Contact Three"));
        assertThat(mapper3.getTargetIds(contact3Eid, EntityId.TYPE_EMAIL_ADDRESS))
                .containsExactly(EntityId.emailAddress("three@doe.com"));
    }

    @Test
    public void testShortcutCallback_onShortcutsAddedOrUpdated_valid() {
        ShortcutInfo shortcut1 =
                new ShortcutInfo.Builder(mContext, "shortcut_id_1")
                        .setShortLabel("Name label john@doe.com")
                        .build();
        shortcut1.addFlags(ShortcutInfo.FLAG_DYNAMIC);
        shortcut1.setCategories(Set.of("category.SHARE_TARGET"));

        ShortcutInfo shortcut2 =
                new ShortcutInfo.Builder(mContext, "shortcut_id_2")
                        .setLongLabel("Long label jane@doe.com")
                        .build();
        shortcut2.addFlags(ShortcutInfo.FLAG_DYNAMIC);
        shortcut2.setCategories(Set.of("category.SHARE_TARGET"));

        // Trigger callback
        notifyShortcutsChanged(
                "com.test.app", List.of(shortcut1, shortcut2), UserHandle.of(TEST_USER_ID));

        // Verify it was debounced
        EntityId s1Eid =
                EntityId.shortcutId(
                        new ShortcutId(
                                UserPackage.of(TEST_USER_ID, "com.test.app"), "shortcut_id_1"));
        EntityId s2Eid =
                EntityId.shortcutId(
                        new ShortcutId(
                                UserPackage.of(TEST_USER_ID, "com.test.app"), "shortcut_id_2"));

        mTestLooper.dispatchAll();
        EntityIdMapper initialMapper =
                mLinkageManager.getEntityLinkages(Set.of(s1Eid, s2Eid), Set.of());
        assertThat(initialMapper.getTargetIds(s1Eid, EntityId.TYPE_NAME)).isEmpty();
        assertThat(initialMapper.getTargetIds(s2Eid, EntityId.TYPE_NAME)).isEmpty();

        // Run the debounced batch write runnable
        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify linkages populated in database
        EntityIdMapper mapper = mLinkageManager.getEntityLinkages(Set.of(s1Eid, s2Eid), Set.of());
        // TODO - b/406810715: Update ShortcutEdge to include field type.
        assertThat(mapper.getTargetIds(s1Eid, EntityId.TYPE_NAME))
                .containsExactly(
                        EntityId.name("Name label john@doe.com"), EntityId.name("john@doe.com"));
        assertThat(mapper.getTargetIds(s2Eid, EntityId.TYPE_NAME))
                .containsExactly(
                        EntityId.name("Long label jane@doe.com"), EntityId.name("jane@doe.com"));
        assertThat(mapper.getTargetIds(s1Eid, EntityId.TYPE_EMAIL_ADDRESS)).isEmpty();
        assertThat(mapper.getTargetIds(s2Eid, EntityId.TYPE_EMAIL_ADDRESS)).isEmpty();
    }

    @Test
    public void testShortcutCallback_gmailPackageFallback() {
        ShortcutInfo shortcut =
                new ShortcutInfo.Builder(mContext, "sender@yahoo.com..john@doe.com")
                        .setShortLabel("jane")
                        .build();
        shortcut.addFlags(ShortcutInfo.FLAG_DYNAMIC);
        shortcut.setCategories(Set.of("category.SHARE_TARGET"));

        notifyShortcutsChanged(
                "com.google.android.gm",
                Collections.singletonList(shortcut),
                UserHandle.of(TEST_USER_ID));

        EntityId shortcutEid =
                EntityId.shortcutId(
                        new ShortcutId(
                                UserPackage.of(TEST_USER_ID, "com.google.android.gm"),
                                "sender@yahoo.com..john@doe.com"));

        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        EntityIdMapper mapper = mLinkageManager.getEntityLinkages(Set.of(shortcutEid), Set.of());
        assertThat(mapper.getTargetIds(shortcutEid, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("john@doe.com"), EntityId.name("jane"));
    }

    @Test
    public void testShortcutCallback_onShortcutsAddedOrUpdated_invalidated() {
        EntityId shortcutEid =
                EntityId.shortcutId(
                        new ShortcutId(
                                UserPackage.of(TEST_USER_ID, "com.test.app"), "shortcut_id"));

        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> initialUpdates = new ArrayMap<>();
        ArrayMap<String, ArraySet<EntityId>> pkgMap = new ArrayMap<>();
        pkgMap.put("shortcut_id", new ArraySet<>(Set.of(EntityId.name("Stale Label"))));
        initialUpdates.put("com.test.app", pkgMap);
        mLinkageManager.updateShortcuts(initialUpdates);

        EntityIdMapper mapperBefore =
                mLinkageManager.getEntityLinkages(Set.of(shortcutEid), Set.of());
        assertThat(mapperBefore.getTargetIds(shortcutEid, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("Stale Label"));

        // Trigger update with an invalid shortcut
        ShortcutInfo shortcut = new ShortcutInfo.Builder(mContext, "shortcut_id").build();

        notifyShortcutsChanged(
                "com.test.app",
                Collections.singletonList(shortcut),
                UserHandle.of(TEST_USER_ID));

        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify linkage has been deleted
        EntityIdMapper mapperAfter =
                mLinkageManager.getEntityLinkages(Set.of(shortcutEid), Set.of());
        assertThat(mapperAfter.getTargetIds(shortcutEid, EntityId.TYPE_NAME)).isEmpty();
    }

    @Test
    public void testShortcutCallback_replacesPreviousTriggerForSamePackage() {
        ShortcutInfo s1 = new ShortcutInfo.Builder(mContext, "s1").setShortLabel("Label 1").build();
        s1.addFlags(ShortcutInfo.FLAG_DYNAMIC);
        s1.setCategories(Set.of("category.SHARE_TARGET"));

        ShortcutInfo s2 = new ShortcutInfo.Builder(mContext, "s2").setShortLabel("Label 2").build();
        s2.addFlags(ShortcutInfo.FLAG_DYNAMIC);
        s2.setCategories(Set.of("category.SHARE_TARGET"));

        notifyShortcutsChanged(
                "com.test.app", Collections.singletonList(s1), UserHandle.of(TEST_USER_ID));
        notifyShortcutsChanged(
                "com.test.app", Collections.singletonList(s2), UserHandle.of(TEST_USER_ID));

        // Move time past quiet period and flush looper
        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify that the second update replaced the first update
        EntityId s1Eid =
                EntityId.shortcutId(
                        new ShortcutId(UserPackage.of(TEST_USER_ID, "com.test.app"), "s1"));
        EntityId s2Eid =
                EntityId.shortcutId(
                        new ShortcutId(UserPackage.of(TEST_USER_ID, "com.test.app"), "s2"));

        EntityIdMapper mapper = mLinkageManager.getEntityLinkages(Set.of(s1Eid, s2Eid), Set.of());

        // s1 should not have any targets because it was overwritten by s2's snapshot
        assertThat(mapper.getTargetIds(s1Eid, EntityId.TYPE_NAME)).isEmpty();

        // s2 should be correctly linked
        assertThat(mapper.getTargetIds(s2Eid, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("Label 2"));
    }

    @Test
    public void testShortcutCallback_onShortcutsRemoved() {
        EntityId shortcutEid =
                EntityId.shortcutId(
                        new ShortcutId(
                                UserPackage.of(TEST_USER_ID, "com.test.app"), "shortcut_id_1"));
        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> initialUpdates = new ArrayMap<>();
        ArrayMap<String, ArraySet<EntityId>> pkgMap = new ArrayMap<>();
        pkgMap.put("shortcut_id_1", new ArraySet<>(Set.of(EntityId.name("Label"))));
        initialUpdates.put("com.test.app", pkgMap);
        mLinkageManager.updateShortcuts(initialUpdates);

        // Disabled / unpinned shortcut triggers removal
        ShortcutInfo shortcut = new ShortcutInfo.Builder(mContext, "shortcut_id_1").build();

        notifyShortcutsChanged(
                "com.test.app",
                Collections.singletonList(shortcut),
                UserHandle.of(TEST_USER_ID));

        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify deleted from real database
        EntityIdMapper mapper = mLinkageManager.getEntityLinkages(Set.of(shortcutEid), Set.of());
        assertThat(mapper.getTargetIds(shortcutEid, EntityId.TYPE_NAME)).isEmpty();
    }

    @Test
    public void testShortcutCallback_onPackageRemoved() {
        EntityId shortcutEid =
                EntityId.shortcutId(
                        new ShortcutId(
                                UserPackage.of(TEST_USER_ID, "com.test.app"), "shortcut_id_1"));
        ArrayMap<String, ArrayMap<String, ArraySet<EntityId>>> initialUpdates = new ArrayMap<>();
        ArrayMap<String, ArraySet<EntityId>> pkgMap = new ArrayMap<>();
        pkgMap.put("shortcut_id_1", new ArraySet<>(Set.of(EntityId.name("Label"))));
        initialUpdates.put("com.test.app", pkgMap);
        mLinkageManager.updateShortcuts(initialUpdates);

        // Verify linkage has been populated initially
        EntityIdMapper mapperBeforeLayout =
                mLinkageManager.getEntityLinkages(Set.of(shortcutEid), Set.of());
        assertThat(mapperBeforeLayout.getTargetIds(shortcutEid, EntityId.TYPE_NAME))
                .containsExactly(EntityId.name("Label"));

        mMockShortcuts.remove("com.test.app");
        getShortcutCallback().onPackageRemoved("com.test.app", UserHandle.of(TEST_USER_ID));

        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify package edges deleted from database
        EntityIdMapper mapper = mLinkageManager.getEntityLinkages(Set.of(shortcutEid), Set.of());
        assertThat(mapper.getTargetIds(shortcutEid, EntityId.TYPE_NAME)).isEmpty();
    }

    @Test
    public void testShortcutCallback_ignoresDifferentUserId() {
        ShortcutInfo shortcut = new ShortcutInfo.Builder(mContext, "shortcut_id").build();

        notifyShortcutsChanged(
                "com.test.app",
                Collections.singletonList(shortcut),
                UserHandle.of(TEST_USER_ID + 1));

        mTestLooper.moveTimeForward(DEBOUNCE_DELAY_MS);
        mTestLooper.dispatchAll();

        // Verify database remains empty (no write triggers executed)
        EntityId shortcutEid =
                EntityId.shortcutId(
                        new ShortcutId(
                                UserPackage.of(TEST_USER_ID, "com.test.app"), "shortcut_id"));
        EntityIdMapper mapper = mLinkageManager.getEntityLinkages(Set.of(shortcutEid), Set.of());
        assertThat(mapper.getTargetIds(shortcutEid, EntityId.TYPE_NAME)).isEmpty();
    }

    // Helper reflection methods to get callback classes from mSyncManager
    private ContentObserver getContactObserver() {
        try {
            Field field = EntityLinkageSyncManager.class.getDeclaredField("mContactObserver");
            field.setAccessible(true);
            return (ContentObserver) field.get(mSyncManager);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private LauncherApps.Callback getShortcutCallback() {
        try {
            Field field = EntityLinkageSyncManager.class.getDeclaredField("mShortcutCallback");
            field.setAccessible(true);
            return (LauncherApps.Callback) field.get(mSyncManager);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private void notifyShortcutsChanged(
            String packageName, List<ShortcutInfo> shortcuts, UserHandle user) {
        mMockShortcuts.put(packageName, shortcuts);
        getShortcutCallback().onShortcutsChanged(packageName, shortcuts, user);
    }

    private static Uri matchesUri(Uri baseUri) {
        return argThat(uri -> uri != null && uri.toString().startsWith(baseUri.toString()));
    }

    private void mockQuery(Uri baseUri, Cursor returnCursor) {
        when(mMockProvider.query(matchesUri(baseUri), any(), any(), any()))
                .thenReturn(returnCursor);
        when(mMockProvider.query(matchesUri(baseUri), any(), any(Bundle.class), any()))
                .thenReturn(returnCursor);
    }
}
