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

package com.android.server.people.prediction.fetch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.*;

import android.app.people.EntityId;
import android.app.people.Feature;
import android.app.people.FeatureId;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.location.CountryDetector;
import android.net.Uri;
import android.provider.Telephony;
import android.test.mock.MockContentProvider;
import android.test.mock.MockContentResolver;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;
import com.google.android.mms.pdu.PduHeaders;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockitoAnnotations;

import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

// NOTE: We are not using TestableContext because it does not support MockContentResolver.
@RunWith(AndroidJUnit4.class)
public class SmsFetcherTest {

    private TestContext mContext;

    private static class TestContext extends android.test.mock.MockContext {
        private final MockContentResolver mResolver;
        private int mPermissionStatus = android.content.pm.PackageManager.PERMISSION_GRANTED;

        TestContext(MockContentResolver resolver) {
            mResolver = resolver;
        }

        void setPermissionStatus(int status) {
            mPermissionStatus = status;
        }

        @Override
        public android.content.ContentResolver getContentResolver() {
            return mResolver;
        }

        @Override
        public int checkCallingOrSelfPermission(String permission) {
            return mPermissionStatus;
        }

        @Override
        public int checkCallingPermission(String permission) {
            return mPermissionStatus;
        }

        @Override
        public String getSystemServiceName(Class<?> serviceClass) {
            if (serviceClass == CountryDetector.class) {
                return Context.COUNTRY_DETECTOR;
            }
            return null;
        }

        @Override
        public Object getSystemService(String name) {
            return null;
        }
    }

    private SmsFetcher mSmsFetcher;
    private RequestContext mRequestContext;
    private MockContentResolver mMockContentResolver;
    private TestSmsProvider mTestSmsProvider;

    private long mNowMillis;
    private long mNowSeconds;

    // Custom provider extending Android's MockContentProvider to support multiple URIs
    private static class TestSmsProvider extends MockContentProvider {
        private final Map<Uri, Cursor> mCursors = new HashMap<>();

        void setCursor(Uri uri, Cursor cursor) {
            mCursors.put(uri, cursor);
        }

        @Override
        public Cursor query(
                Uri uri,
                String[] projection,
                String selection,
                String[] selectionArgs,
                String sortOrder) {
            return getCursorForUri(uri);
        }

        @Override
        public Cursor query(
                Uri uri,
                String[] projection,
                android.os.Bundle queryArgs,
                android.os.CancellationSignal cancellationSignal) {
            return getCursorForUri(uri);
        }

        private Cursor getCursorForUri(Uri uri) {
            // Try exact match
            Cursor cursor = mCursors.get(uri);
            if (cursor != null) {
                return cursor;
            }
            // Try matching by authority and path prefix (simple fallback)
            for (Map.Entry<Uri, Cursor> entry : mCursors.entrySet()) {
                if (uri.toString().startsWith(entry.getKey().toString())) {
                    return entry.getValue();
                }
            }
            return new MatrixCursor(new String[] {}); // Return empty cursor by default
        }
    }

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);

        mMockContentResolver = new MockContentResolver();
        mContext = new TestContext(mMockContentResolver);

        mSmsFetcher = SmsFetcher.getInstance();

        mNowMillis = Instant.now().toEpochMilli();
        mNowSeconds = mNowMillis / 1000;

        // Request SMS_SENT_TIME_MILLIS feature
        mRequestContext =
                new RequestContext(
                        mContext,
                        mContext,
                        Instant.ofEpochMilli(mNowMillis),
                        Collections.singleton(FeatureId.FEATURE_SMS_SENT_TIME_MILLIS));

        mTestSmsProvider = new TestSmsProvider();
        mMockContentResolver.addProvider(
                Telephony.Sms.CONTENT_URI.getAuthority(), mTestSmsProvider);
        mMockContentResolver.addProvider(
                Telephony.Mms.CONTENT_URI.getAuthority(), mTestSmsProvider);
    }

    @Test
    public void testFetchAll_returnsNotNull() {
        assertNotNull(mSmsFetcher.fetchAll(mRequestContext));
    }

    @Test
    public void testFetchAll_withSmsData() {
        MatrixCursor cursor =
                new MatrixCursor(
                        new String[] {
                            Telephony.Sms.ADDRESS,
                            Telephony.Sms.DATE,
                            Telephony.Sms.BODY,
                            Telephony.Sms.TYPE
                        });
        cursor.addRow(
                new Object[] {"1234567890", mNowMillis, "Hello", Telephony.Sms.MESSAGE_TYPE_SENT});

        mTestSmsProvider.setCursor(Telephony.Sms.CONTENT_URI, cursor);

        EntityStore.Builder builder = mSmsFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertFalse(entities.isEmpty());

        EntityId expectedId = EntityId.phoneNumber("1234567890");
        EntityInternal entity =
                entities.stream()
                        .filter(e -> e.getCore().build().getId().equals(expectedId))
                        .findFirst()
                        .orElse(null);
        assertNotNull(entity);
        assertEquals(expectedId, entity.getCore().build().getId());

        // Verify feature value
        Feature feature = entity.getFeature(FeatureId.FEATURE_SMS_SENT_TIME_MILLIS);
        assertNotNull(feature);
        assertFalse(feature.getLongValues().isEmpty());
        assertEquals(Long.valueOf(mNowMillis), feature.getLongValues().get(0));
    }

    @Test
    public void testFetchAll_withMmsData() {
        Uri mmsUri = Telephony.Mms.CONTENT_URI;
        MatrixCursor mmsCursor =
                new MatrixCursor(
                        new String[] {
                            Telephony.Mms._ID,
                            Telephony.Mms.DATE,
                            Telephony.Mms.MESSAGE_BOX,
                            Telephony.Mms.THREAD_ID
                        });
        mmsCursor.addRow(
                new Object[] {
                    1L, mNowSeconds, Telephony.Mms.MESSAGE_BOX_SENT, 100L
                }); // Msg_box 2 = Sent
        mTestSmsProvider.setCursor(mmsUri, mmsCursor);

        Uri addrUri = Telephony.Mms.Addr.getAddrUriForMessage("1");
        MatrixCursor addrCursor =
                new MatrixCursor(
                        new String[] {Telephony.Mms.Addr.ADDRESS, Telephony.Mms.Addr.TYPE});
        addrCursor.addRow(new Object[] {"0987654321", PduHeaders.TO});
        mTestSmsProvider.setCursor(addrUri, addrCursor);

        EntityStore.Builder builder = mSmsFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertFalse(entities.isEmpty());

        EntityId expectedId = EntityId.phoneNumber("0987654321");
        EntityInternal entity =
                entities.stream()
                        .filter(e -> e.getCore().build().getId().equals(expectedId))
                        .findFirst()
                        .orElse(null);
        assertNotNull(entity);
        assertEquals(expectedId, entity.getCore().build().getId());

        // Verify feature value (multiplied by 1000)
        Feature feature = entity.getFeature(FeatureId.FEATURE_SMS_SENT_TIME_MILLIS);
        assertNotNull(feature);
        assertFalse(feature.getLongValues().isEmpty());
        assertEquals(Long.valueOf(mNowSeconds * 1000L), feature.getLongValues().get(0));
    }

    @Test
    public void testFetchSpecific_withSmsData() {
        MatrixCursor cursor = new MatrixCursor(new String[] {"address", "date", "body", "type"});
        cursor.addRow(
                new Object[] {"1234567890", mNowMillis, "Hello", Telephony.Sms.MESSAGE_TYPE_SENT});

        mTestSmsProvider.setCursor(Telephony.Sms.CONTENT_URI, cursor);

        EntityId targetId = EntityId.phoneNumber("1234567890");
        Set<EntityId> targets = Collections.singleton(targetId);

        EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertFalse(entities.isEmpty());

        EntityInternal entity =
                entities.stream()
                        .filter(e -> e.getCore().build().getId().equals(targetId))
                        .findFirst()
                        .orElse(null);
        assertNotNull(entity);
        assertEquals(targetId, entity.getCore().build().getId());

        // Verify feature value
        Feature feature = entity.getFeature(FeatureId.FEATURE_SMS_SENT_TIME_MILLIS);
        assertNotNull(feature);
        assertFalse(feature.getLongValues().isEmpty());
        assertEquals(Long.valueOf(mNowMillis), feature.getLongValues().get(0));
    }

    @Test
    public void testFetchSpecific_withMmsData() {
        Uri mmsUri = Uri.parse("content://mms");
        MatrixCursor mmsCursor =
                new MatrixCursor(new String[] {"_id", "date", "msg_box", "thread_id"});
        mmsCursor.addRow(new Object[] {1L, mNowSeconds, Telephony.Mms.MESSAGE_BOX_SENT, 100L});
        mTestSmsProvider.setCursor(mmsUri, mmsCursor);

        Uri addrUri = Uri.parse("content://mms/1/addr");
        MatrixCursor addrCursor = new MatrixCursor(new String[] {"address", "type"});
        addrCursor.addRow(new Object[] {"0987654321", PduHeaders.TO});
        mTestSmsProvider.setCursor(addrUri, addrCursor);

        EntityId targetId = EntityId.phoneNumber("0987654321");
        Set<EntityId> targets = Collections.singleton(targetId);

        EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertFalse(entities.isEmpty());

        EntityInternal entity =
                entities.stream()
                        .filter(e -> e.getCore().build().getId().equals(targetId))
                        .findFirst()
                        .orElse(null);
        assertNotNull(entity);
        assertEquals(targetId, entity.getCore().build().getId());

        // Verify feature value (multiplied by 1000)
        Feature feature = entity.getFeature(FeatureId.FEATURE_SMS_SENT_TIME_MILLIS);
        assertNotNull(feature);
        assertFalse(feature.getLongValues().isEmpty());
        assertEquals(Long.valueOf(mNowSeconds * 1000L), feature.getLongValues().get(0));
    }

    @Test
    public void testFetchSpecific_withNormalization() {
        java.util.Locale originalLocale = java.util.Locale.getDefault();
        java.util.Locale.setDefault(java.util.Locale.US);
        try {
            MatrixCursor cursor = new MatrixCursor(new String[] {"address", "date"});
            cursor.addRow(new Object[] {"+12025550111", mNowMillis});
            mTestSmsProvider.setCursor(Telephony.Sms.CONTENT_URI, cursor);

            EntityId targetId = EntityId.phoneNumber("(202) 555-0111");
            Set<EntityId> targets = Collections.singleton(targetId);

            EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
            assertNotNull(builder);

            EntityStore store = builder.build();
            List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
            assertFalse(entities.isEmpty());

            EntityId expectedId = EntityId.phoneNumber("+12025550111");
            EntityInternal entity = entities.get(0);
            assertEquals(expectedId, entity.getCore().build().getId());
        } finally {
            java.util.Locale.setDefault(originalLocale);
        }
    }

    @Test
    public void testFetchSpecific_withUnnormalizableMatch() {
        java.util.Locale originalLocale = java.util.Locale.getDefault();
        java.util.Locale.setDefault(java.util.Locale.US);
        try {
            MatrixCursor cursor = new MatrixCursor(new String[] {"address", "date"});
            cursor.addRow(new Object[] {"123", mNowMillis});
            mTestSmsProvider.setCursor(Telephony.Sms.CONTENT_URI, cursor);

            EntityId targetId = EntityId.phoneNumber("123");
            Set<EntityId> targets = Collections.singleton(targetId);

            EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
            assertNotNull(builder);

            EntityStore store = builder.build();
            List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
            assertFalse(entities.isEmpty());

            EntityInternal entity = entities.get(0);
            assertEquals(targetId, entity.getCore().build().getId());
        } finally {
            java.util.Locale.setDefault(originalLocale);
        }
    }

    @Test
    public void testFetchAll_ignoredIfFeatureNotRequested() {
        // Create context without SMS_SENT_TIME_MILLIS
        RequestContext emptyContext =
                new RequestContext(mContext, mContext, Instant.now(), Collections.emptySet());

        MatrixCursor cursor = new MatrixCursor(new String[] {"address", "date"});
        cursor.addRow(new Object[] {"1234567890", mNowMillis});
        mTestSmsProvider.setCursor(Telephony.Sms.CONTENT_URI, cursor);

        EntityStore.Builder builder = mSmsFetcher.fetchAll(emptyContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertTrue(entities.isEmpty()); // Should be empty because feature was not requested
    }

    @Test
    public void testFetchSpecific_emptyTargets() {
        EntityStore.Builder builder =
                mSmsFetcher.fetchSpecific(mRequestContext, Collections.emptySet());
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }

    @Test
    public void testFetchInternal_permissionDenied() {
        mContext.setPermissionStatus(android.content.pm.PackageManager.PERMISSION_DENIED);

        EntityStore.Builder builder = mSmsFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }

    @Test
    public void testFetchSpecific_permissionDenied() {
        mContext.setPermissionStatus(android.content.pm.PackageManager.PERMISSION_DENIED);

        EntityId targetId = EntityId.phoneNumber("1234567890");
        Set<EntityId> targets = Collections.singleton(targetId);

        EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertEquals(0, store.getEntitiesStream().count());
    }

    @Test
    public void testFetchSpecific_multipleTargets() {
        MatrixCursor cursor =
                new MatrixCursor(
                        new String[] {
                            Telephony.Sms.ADDRESS,
                            Telephony.Sms.DATE,
                            Telephony.Sms.BODY,
                            Telephony.Sms.TYPE
                        });
        cursor.addRow(
                new Object[] {"1234567890", mNowMillis, "Hello", Telephony.Sms.MESSAGE_TYPE_SENT});
        cursor.addRow(
                new Object[] {"0987654321", mNowMillis, "World", Telephony.Sms.MESSAGE_TYPE_SENT});

        mTestSmsProvider.setCursor(Telephony.Sms.CONTENT_URI, cursor);

        EntityId targetId1 = EntityId.phoneNumber("1234567890");
        EntityId targetId2 = EntityId.phoneNumber("0987654321");
        Set<EntityId> targets = Set.of(targetId1, targetId2);

        EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertEquals(2, entities.size());
    }

    @Test
    public void testFetchAll_withMmsData_includesCcAndBcc() {
        Uri mmsUri = Telephony.Mms.CONTENT_URI;
        MatrixCursor mmsCursor =
                new MatrixCursor(
                        new String[] {
                            Telephony.Mms._ID,
                            Telephony.Mms.DATE,
                            Telephony.Mms.MESSAGE_BOX,
                            Telephony.Mms.THREAD_ID
                        });
        mmsCursor.addRow(new Object[] {1L, mNowSeconds, Telephony.Mms.MESSAGE_BOX_SENT, 100L});
        mTestSmsProvider.setCursor(mmsUri, mmsCursor);

        Uri addrUri = Telephony.Mms.Addr.getAddrUriForMessage("1");
        MatrixCursor addrCursor =
                new MatrixCursor(
                        new String[] {Telephony.Mms.Addr.ADDRESS, Telephony.Mms.Addr.TYPE});
        addrCursor.addRow(new Object[] {"0987654321", PduHeaders.TO});
        addrCursor.addRow(new Object[] {"1122334455", PduHeaders.CC});
        addrCursor.addRow(new Object[] {"5544332211", PduHeaders.BCC});
        mTestSmsProvider.setCursor(addrUri, addrCursor);

        EntityStore.Builder builder = mSmsFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertEquals(3, entities.size());

        Set<EntityId> entityIds =
                entities.stream().map(e -> e.getCore().build().getId()).collect(Collectors.toSet());

        assertTrue(entityIds.contains(EntityId.phoneNumber("0987654321")));
        assertTrue(entityIds.contains(EntityId.phoneNumber("1122334455")));
        assertTrue(entityIds.contains(EntityId.phoneNumber("5544332211")));
    }

    @Test
    public void testFetchSpecific_withMmsData_includesCcAndBcc() {
        Uri mmsUri = Telephony.Mms.CONTENT_URI;
        MatrixCursor mmsCursor =
                new MatrixCursor(
                        new String[] {
                            Telephony.Mms._ID,
                            Telephony.Mms.DATE,
                            Telephony.Mms.MESSAGE_BOX,
                            Telephony.Mms.THREAD_ID
                        });
        mmsCursor.addRow(new Object[] {1L, mNowSeconds, Telephony.Mms.MESSAGE_BOX_SENT, 100L});
        mTestSmsProvider.setCursor(mmsUri, mmsCursor);

        Uri addrUri = Telephony.Mms.Addr.getAddrUriForMessage("1");
        MatrixCursor addrCursor =
                new MatrixCursor(
                        new String[] {Telephony.Mms.Addr.ADDRESS, Telephony.Mms.Addr.TYPE});
        addrCursor.addRow(new Object[] {"0987654321", PduHeaders.TO});
        addrCursor.addRow(new Object[] {"1122334455", PduHeaders.CC});
        addrCursor.addRow(new Object[] {"5544332211", PduHeaders.BCC});
        mTestSmsProvider.setCursor(addrUri, addrCursor);

        EntityId targetId1 = EntityId.phoneNumber("1122334455"); // CC
        EntityId targetId2 = EntityId.phoneNumber("5544332211"); // BCC
        Set<EntityId> targets = Set.of(targetId1, targetId2);

        EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntitiesStream().collect(Collectors.toList());
        assertEquals(2, entities.size());

        Set<EntityId> entityIds =
                entities.stream().map(e -> e.getCore().build().getId()).collect(Collectors.toSet());

        assertTrue(entityIds.contains(targetId1));
        assertTrue(entityIds.contains(targetId2));
    }
}
