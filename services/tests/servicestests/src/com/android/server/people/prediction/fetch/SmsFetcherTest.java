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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.people.EntityId;
import android.app.people.Feature;
import android.app.people.FeatureId;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.location.CountryDetector;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.Telephony;
import android.test.mock.MockContentProvider;
import android.test.mock.MockContentResolver;
import android.test.mock.MockContext;
import android.util.ArrayMap;
import android.util.ArraySet;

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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

// NOTE: We are not using TestableContext because it does not support MockContentResolver.
@RunWith(AndroidJUnit4.class)
public class SmsFetcherTest {

    @NonNull private TestContext mContext;

    private static class TestContext extends MockContext {
        @NonNull private final MockContentResolver mResolver;
        private int mPermissionStatus = PackageManager.PERMISSION_GRANTED;

        TestContext(@NonNull MockContentResolver resolver) {
            mResolver = resolver;
        }

        void setPermissionStatus(int status) {
            mPermissionStatus = status;
        }

        @Override
        @NonNull
        public ContentResolver getContentResolver() {
            return mResolver;
        }

        @Override
        public int checkCallingOrSelfPermission(@NonNull String permission) {
            return mPermissionStatus;
        }

        @Override
        public int checkCallingPermission(@NonNull String permission) {
            return mPermissionStatus;
        }

        @Override
        @Nullable
        public String getSystemServiceName(@NonNull Class<?> serviceClass) {
            if (serviceClass == CountryDetector.class) {
                return Context.COUNTRY_DETECTOR;
            }
            return null;
        }

        @Override
        @Nullable
        public Object getSystemService(@NonNull String name) {
            return null;
        }
    }

    @NonNull private SmsFetcher mSmsFetcher;
    @NonNull private RequestContext mRequestContext;
    @NonNull private MockContentResolver mMockContentResolver;
    @NonNull private TestSmsProvider mTestSmsProvider;

    private long mNowMillis;
    private long mNowSeconds;

    // Custom provider extending Android's MockContentProvider to support multiple URIs
    private static class TestSmsProvider extends MockContentProvider {
        private static final String TRANSPORT_TYPE_SMS = "sms";
        private static final String TRANSPORT_TYPE_MMS = "mms";
        private static final String AUTHORITY_MMS_SMS = "mms-sms";
        private static final String PATH_CONVERSATIONS = "/conversations";
        private static final String PATH_CANONICAL_ADDRESSES = "/canonical-addresses";
        private static final String PATH_COMPLETE_CONVERSATIONS = "/complete-conversations";
        private static final String COLUMN_ID = "_id";
        private static final String COLUMN_RECIPIENT_IDS = "recipient_ids";
        private static final String COLUMN_DATE = "date";
        private static final String COLUMN_ADDRESS = "address";
        private static final String COLUMN_THREAD_ID = "thread_id";
        private static final String COLUMN_TRANSPORT_TYPE = "transport_type";
        private static final String COLUMN_TYPE = "type";
        private static final String COLUMN_MSG_BOX = "msg_box";
        private static final long INITIAL_THREAD_ID = 1000L;
        private static final long THREAD_ID_OFFSET_SMS = 10000L;
        private static final String[] PROJECTION_CONVERSATIONS =
                new String[] {COLUMN_ID, COLUMN_RECIPIENT_IDS, COLUMN_DATE};
        private static final String[] PROJECTION_CANONICAL_ADDRESSES =
                new String[] {COLUMN_ID, COLUMN_ADDRESS};
        private static final String[] PROJECTION_COMPLETE_CONVERSATIONS =
                new String[] {
                    COLUMN_THREAD_ID,
                    COLUMN_DATE,
                    COLUMN_TRANSPORT_TYPE,
                    COLUMN_TYPE,
                    COLUMN_MSG_BOX
                };
        private static final String[] EMPTY_PROJECTION = new String[] {};
        private static final String CLAUSE_THREAD_ID_IN = COLUMN_THREAD_ID + " IN";

        @NonNull private final Map<Uri, Cursor> mCursors = new ArrayMap<>();

        // Helper classes for parsed message data
        private static class TempMessage {
            @Nullable String transportType; // "sms" or "mms"
            long threadId;
            long date; // raw date (ms for SMS, seconds for MMS)
            @Nullable String address; // SMS address
            @NonNull final List<TempAddr> addrs = new ArrayList<>(); // MMS addresses
            int type; // SMS type
            int msgBox; // MMS box
            long id; // MMS ID
        }

        private static class TempAddr {
            @Nullable String address;
            int type;
        }

        private boolean mParsed = false;
        @NonNull private final List<TempMessage> mMessages = new ArrayList<>();
        @NonNull private final Map<String, Long> mAddressToRecipientIdMap = new ArrayMap<>();
        @NonNull private final Map<Long, String> mRecipientIdToAddressMap = new ArrayMap<>();
        @NonNull private final Map<Long, Set<Long>> mThreadToRecipientIdsMap = new ArrayMap<>();

        void setCursor(@NonNull Uri uri, @NonNull Cursor cursor) {
            mCursors.put(uri, cursor);
            mParsed = false; // Reset parsing
        }

        private void parseCursorsIfNeeded() {
            if (mParsed) {
                return;
            }
            mMessages.clear();
            mAddressToRecipientIdMap.clear();
            mRecipientIdToAddressMap.clear();
            mThreadToRecipientIdsMap.clear();

            long nextThreadId = INITIAL_THREAD_ID;

            // 1. Parse SMS Cursor
            Cursor smsCursor = mCursors.get(Telephony.Sms.CONTENT_URI);
            if (smsCursor != null) {
                int pos = smsCursor.getPosition();
                smsCursor.moveToPosition(-1);
                int addressIdx = smsCursor.getColumnIndex(Telephony.Sms.ADDRESS);
                int dateIdx = smsCursor.getColumnIndex(Telephony.Sms.DATE);
                int typeIdx = smsCursor.getColumnIndex(Telephony.Sms.TYPE);

                while (smsCursor.moveToNext()) {
                    TempMessage msg = new TempMessage();
                    msg.transportType = TRANSPORT_TYPE_SMS;
                    msg.address = addressIdx != -1 ? smsCursor.getString(addressIdx) : null;
                    msg.date = dateIdx != -1 ? smsCursor.getLong(dateIdx) : 0L;
                    msg.type =
                            typeIdx != -1
                                    ? smsCursor.getInt(typeIdx)
                                    : Telephony.Sms.MESSAGE_TYPE_SENT;

                    if (msg.address != null) {
                        long recId =
                                mAddressToRecipientIdMap.computeIfAbsent(
                                        msg.address,
                                        k -> {
                                            long id = 1L + mAddressToRecipientIdMap.size();
                                            mRecipientIdToAddressMap.put(id, k);
                                            return id;
                                        });
                        msg.threadId = THREAD_ID_OFFSET_SMS + recId;
                        mThreadToRecipientIdsMap
                                .computeIfAbsent(msg.threadId, k -> new ArraySet<>())
                                .add(recId);
                    }
                    mMessages.add(msg);
                }
                smsCursor.moveToPosition(pos);
            }

            // 2. Parse MMS Cursor
            Cursor mmsCursor = mCursors.get(Telephony.Mms.CONTENT_URI);
            if (mmsCursor != null) {
                int pos = mmsCursor.getPosition();
                mmsCursor.moveToPosition(-1);
                int idIdx = mmsCursor.getColumnIndex(Telephony.Mms._ID);
                int dateIdx = mmsCursor.getColumnIndex(Telephony.Mms.DATE);
                int msgBoxIdx = mmsCursor.getColumnIndex(Telephony.Mms.MESSAGE_BOX);
                int threadIdIdx = mmsCursor.getColumnIndex(Telephony.Mms.THREAD_ID);

                while (mmsCursor.moveToNext()) {
                    TempMessage msg = new TempMessage();
                    msg.transportType = TRANSPORT_TYPE_MMS;
                    msg.id = idIdx != -1 ? mmsCursor.getLong(idIdx) : 0L;
                    msg.date = dateIdx != -1 ? mmsCursor.getLong(dateIdx) : 0L;
                    msg.msgBox =
                            msgBoxIdx != -1
                                    ? mmsCursor.getInt(msgBoxIdx)
                                    : Telephony.Mms.MESSAGE_BOX_SENT;
                    msg.threadId =
                            threadIdIdx != -1 ? mmsCursor.getLong(threadIdIdx) : nextThreadId++;

                    Uri addrUri = Telephony.Mms.Addr.getAddrUriForMessage(String.valueOf(msg.id));
                    Cursor addrCursor = getCursorForUri(addrUri);
                    if (addrCursor != null && addrCursor != mmsCursor && addrCursor != smsCursor) {
                        int addrPos = addrCursor.getPosition();
                        addrCursor.moveToPosition(-1);
                        int addrAddressIdx = addrCursor.getColumnIndex(Telephony.Mms.Addr.ADDRESS);
                        int addrTypeIdx = addrCursor.getColumnIndex(Telephony.Mms.Addr.TYPE);
                        while (addrCursor.moveToNext()) {
                            TempAddr addr = new TempAddr();
                            addr.address =
                                    addrAddressIdx != -1
                                            ? addrCursor.getString(addrAddressIdx)
                                            : null;
                            addr.type = addrTypeIdx != -1 ? addrCursor.getInt(addrTypeIdx) : 0;
                            if (addr.address != null) {
                                msg.addrs.add(addr);
                                long recId =
                                        mAddressToRecipientIdMap.computeIfAbsent(
                                                addr.address,
                                                k -> {
                                                    long id = 1L + mAddressToRecipientIdMap.size();
                                                    mRecipientIdToAddressMap.put(id, k);
                                                    return id;
                                                });
                                mThreadToRecipientIdsMap
                                        .computeIfAbsent(msg.threadId, k -> new ArraySet<>())
                                        .add(recId);
                            }
                        }
                        addrCursor.moveToPosition(addrPos);
                    }
                    mMessages.add(msg);
                }
                mmsCursor.moveToPosition(pos);
            }
            mParsed = true;
        }

        @Override
        @Nullable
        public Cursor query(
                @NonNull Uri uri,
                @Nullable String[] projection,
                @Nullable String selection,
                @Nullable String[] selectionArgs,
                @Nullable String sortOrder) {
            parseCursorsIfNeeded();

            String auth = uri.getAuthority();
            String path = uri.getPath();

            if (AUTHORITY_MMS_SMS.equals(auth) && path != null) {
                switch (path) {
                    case PATH_CONVERSATIONS -> {
                        MatrixCursor cursor =
                                new MatrixCursor(
                                        projection != null ? projection : PROJECTION_CONVERSATIONS);
                        for (Map.Entry<Long, Set<Long>> entry :
                                mThreadToRecipientIdsMap.entrySet()) {
                            long threadId = entry.getKey();
                            Set<Long> recIds = entry.getValue();

                            long latestDate = 0;
                            for (TempMessage msg : mMessages) {
                                if (msg.threadId == threadId) {
                                    long msgDateMs =
                                            TRANSPORT_TYPE_SMS.equals(msg.transportType)
                                                    ? msg.date
                                                    : msg.date * 1000L;
                                    if (msgDateMs > latestDate) {
                                        latestDate = msgDateMs;
                                    }
                                }
                            }

                            StringBuilder recIdsStr = new StringBuilder();
                            int i = 0;
                            int size = recIds.size();
                            for (Long recId : recIds) {
                                recIdsStr.append(recId);
                                if (i++ < size - 1) {
                                    recIdsStr.append(" ");
                                }
                            }

                            Object[] row = new Object[cursor.getColumnCount()];
                            for (int col = 0; col < cursor.getColumnCount(); col++) {
                                String colName = cursor.getColumnName(col);
                                switch (colName) {
                                    case COLUMN_ID -> row[col] = threadId;
                                    case COLUMN_RECIPIENT_IDS -> row[col] = recIdsStr.toString();
                                    case COLUMN_DATE -> row[col] = latestDate;
                                }
                            }
                            cursor.addRow(row);
                        }
                        return cursor;
                    }
                    case PATH_CANONICAL_ADDRESSES -> {
                        MatrixCursor cursor =
                                new MatrixCursor(
                                        projection != null
                                                ? projection
                                                : PROJECTION_CANONICAL_ADDRESSES);
                        Set<Long> filterIds = null;
                        if (selection != null && selection.contains("IN")) {
                            filterIds = new ArraySet<>();
                            int openBrace = selection.indexOf("(");
                            int closeBrace = selection.indexOf(")");
                            if (openBrace != -1 && closeBrace != -1) {
                                String idsPart = selection.substring(openBrace + 1, closeBrace);
                                for (String idStr : idsPart.split(",")) {
                                    try {
                                        filterIds.add(Long.parseLong(idStr.trim()));
                                    } catch (NumberFormatException e) {
                                        // ignore
                                    }
                                }
                            }
                        }

                        for (Map.Entry<Long, String> entry : mRecipientIdToAddressMap.entrySet()) {
                            long id = entry.getKey();
                            String address = entry.getValue();
                            if (filterIds == null || filterIds.contains(id)) {
                                Object[] row = new Object[cursor.getColumnCount()];
                                for (int col = 0; col < cursor.getColumnCount(); col++) {
                                    String colName = cursor.getColumnName(col);
                                    switch (colName) {
                                        case COLUMN_ID -> row[col] = id;
                                        case COLUMN_ADDRESS -> row[col] = address;
                                    }
                                }
                                cursor.addRow(row);
                            }
                        }
                        return cursor;
                    }
                    case PATH_COMPLETE_CONVERSATIONS -> {
                        MatrixCursor cursor =
                                new MatrixCursor(
                                        projection != null
                                                ? projection
                                                : PROJECTION_COMPLETE_CONVERSATIONS);
                        Set<Long> filterThreadIds = null;
                        if (selection != null && selection.contains(CLAUSE_THREAD_ID_IN)) {
                            filterThreadIds = new ArraySet<>();
                            int start = selection.indexOf(CLAUSE_THREAD_ID_IN);
                            int openBrace = selection.indexOf("(", start);
                            int closeBrace = selection.indexOf(")", openBrace);
                            if (openBrace != -1 && closeBrace != -1) {
                                String idsPart = selection.substring(openBrace + 1, closeBrace);
                                for (String idStr : idsPart.split(",")) {
                                    try {
                                        filterThreadIds.add(Long.parseLong(idStr.trim()));
                                    } catch (NumberFormatException e) {
                                        // ignore
                                    }
                                }
                            }
                        }

                        for (TempMessage msg : mMessages) {
                            if (filterThreadIds == null || filterThreadIds.contains(msg.threadId)) {
                                Object[] row = new Object[cursor.getColumnCount()];
                                for (int col = 0; col < cursor.getColumnCount(); col++) {
                                    String colName = cursor.getColumnName(col);
                                    switch (colName) {
                                        case COLUMN_THREAD_ID -> row[col] = msg.threadId;
                                        case COLUMN_DATE -> row[col] = msg.date;
                                        case COLUMN_TRANSPORT_TYPE -> row[col] = msg.transportType;
                                        case COLUMN_TYPE ->
                                                row[col] =
                                                        TRANSPORT_TYPE_SMS.equals(msg.transportType)
                                                                ? msg.type
                                                                : null;
                                        case COLUMN_MSG_BOX ->
                                                row[col] =
                                                        TRANSPORT_TYPE_MMS.equals(msg.transportType)
                                                                ? msg.msgBox
                                                                : null;
                                    }
                                }
                                cursor.addRow(row);
                            }
                        }
                        return cursor;
                    }
                }
            }

            return getCursorForUri(uri);
        }

        @Override
        @Nullable
        public Cursor query(
                @NonNull Uri uri,
                @Nullable String[] projection,
                @Nullable Bundle queryArgs,
                @Nullable CancellationSignal cancellationSignal) {
            return query(uri, projection, (String) null, (String[]) null, (String) null);
        }

        @Nullable
        private Cursor getCursorForUri(@NonNull Uri uri) {
            Cursor cursor = mCursors.get(uri);
            if (cursor != null) {
                return cursor;
            }
            for (Map.Entry<Uri, Cursor> entry : mCursors.entrySet()) {
                if (uri.toString().startsWith(entry.getKey().toString())) {
                    return entry.getValue();
                }
            }
            return new MatrixCursor(EMPTY_PROJECTION);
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
        mMockContentResolver.addProvider(
                Telephony.MmsSms.CONTENT_URI.getAuthority(), mTestSmsProvider);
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
        List<EntityInternal> entities = store.getEntities();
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
        List<EntityInternal> entities = store.getEntities();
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

        EntityId targetId = EntityId.phoneNumber("1234567890");
        Set<EntityId> targets = Collections.singleton(targetId);

        EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntities();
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
        mTestSmsProvider.setCursor(addrUri, addrCursor);

        EntityId targetId = EntityId.phoneNumber("0987654321");
        Set<EntityId> targets = Collections.singleton(targetId);

        EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntities();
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
        Locale originalLocale = Locale.getDefault();
        Locale.setDefault(Locale.US);
        try {
            MatrixCursor cursor =
                    new MatrixCursor(new String[] {Telephony.Sms.ADDRESS, Telephony.Sms.DATE});
            cursor.addRow(new Object[] {"+12025550111", mNowMillis});
            mTestSmsProvider.setCursor(Telephony.Sms.CONTENT_URI, cursor);

            EntityId targetId = EntityId.phoneNumber("(202) 555-0111");
            Set<EntityId> targets = Collections.singleton(targetId);

            EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
            assertNotNull(builder);

            EntityStore store = builder.build();
            List<EntityInternal> entities = store.getEntities();
            assertFalse(entities.isEmpty());

            EntityId expectedId = EntityId.phoneNumber("+12025550111");
            EntityInternal entity = entities.get(0);
            assertEquals(expectedId, entity.getCore().build().getId());
        } finally {
            Locale.setDefault(originalLocale);
        }
    }

    @Test
    public void testFetchSpecific_withUnnormalizableMatch() {
        Locale originalLocale = Locale.getDefault();
        Locale.setDefault(Locale.US);
        try {
            MatrixCursor cursor =
                    new MatrixCursor(new String[] {Telephony.Sms.ADDRESS, Telephony.Sms.DATE});
            cursor.addRow(new Object[] {"123", mNowMillis});
            mTestSmsProvider.setCursor(Telephony.Sms.CONTENT_URI, cursor);

            EntityId targetId = EntityId.phoneNumber("123");
            Set<EntityId> targets = Collections.singleton(targetId);

            EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
            assertNotNull(builder);

            EntityStore store = builder.build();
            List<EntityInternal> entities = store.getEntities();
            assertFalse(entities.isEmpty());

            EntityInternal entity = entities.get(0);
            assertEquals(targetId, entity.getCore().build().getId());
        } finally {
            Locale.setDefault(originalLocale);
        }
    }

    @Test
    public void testFetchAll_ignoredIfFeatureNotRequested() {
        // Create context without SMS_SENT_TIME_MILLIS
        RequestContext emptyContext =
                new RequestContext(mContext, mContext, Instant.now(), Collections.emptySet());

        MatrixCursor cursor =
                new MatrixCursor(new String[] {Telephony.Sms.ADDRESS, Telephony.Sms.DATE});
        cursor.addRow(new Object[] {"1234567890", mNowMillis});
        mTestSmsProvider.setCursor(Telephony.Sms.CONTENT_URI, cursor);

        EntityStore.Builder builder = mSmsFetcher.fetchAll(emptyContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntities();
        assertTrue(entities.isEmpty()); // Should be empty because feature was not requested
    }

    @Test
    public void testFetchSpecific_emptyTargets() {
        EntityStore.Builder builder =
                mSmsFetcher.fetchSpecific(mRequestContext, Collections.emptySet());
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertTrue(store.getEntities().isEmpty());
    }

    @Test
    public void testFetchInternal_permissionDenied() {
        mContext.setPermissionStatus(PackageManager.PERMISSION_DENIED);

        EntityStore.Builder builder = mSmsFetcher.fetchAll(mRequestContext);
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertTrue(store.getEntities().isEmpty());
    }

    @Test
    public void testFetchSpecific_permissionDenied() {
        mContext.setPermissionStatus(PackageManager.PERMISSION_DENIED);

        EntityId targetId = EntityId.phoneNumber("1234567890");
        Set<EntityId> targets = Collections.singleton(targetId);

        EntityStore.Builder builder = mSmsFetcher.fetchSpecific(mRequestContext, targets);
        assertNotNull(builder);
        EntityStore store = builder.build();
        assertTrue(store.getEntities().isEmpty());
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
        List<EntityInternal> entities = store.getEntities();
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
        List<EntityInternal> entities = store.getEntities();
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
        List<EntityInternal> entities = store.getEntities();
        assertEquals(2, entities.size());

        Set<EntityId> entityIds =
                entities.stream().map(e -> e.getCore().build().getId()).collect(Collectors.toSet());

        assertTrue(entityIds.contains(targetId1));
        assertTrue(entityIds.contains(targetId2));
    }

    @Test
    public void testFetchAll_nonSystemUser_queriesCallingContext() {
        MockContentResolver callingResolver = new MockContentResolver();
        TestContext callingContext = new TestContext(callingResolver);
        TestSmsProvider callingProvider = new TestSmsProvider();
        callingResolver.addProvider(Telephony.Sms.CONTENT_URI.getAuthority(), callingProvider);
        callingResolver.addProvider(Telephony.Mms.CONTENT_URI.getAuthority(), callingProvider);
        callingResolver.addProvider(Telephony.MmsSms.CONTENT_URI.getAuthority(), callingProvider);

        MatrixCursor cursor =
                new MatrixCursor(
                        new String[] {
                            Telephony.Sms.ADDRESS,
                            Telephony.Sms.DATE,
                            Telephony.Sms.BODY,
                            Telephony.Sms.TYPE
                        });
        cursor.addRow(
                new Object[] {
                    "9998887777",
                    mNowMillis,
                    "NonSystemUserMessage",
                    Telephony.Sms.MESSAGE_TYPE_SENT
                });
        callingProvider.setCursor(Telephony.Sms.CONTENT_URI, cursor);

        RequestContext nonSystemUserContext =
                new RequestContext(
                        mContext,
                        callingContext,
                        Instant.ofEpochMilli(mNowMillis),
                        Collections.singleton(FeatureId.FEATURE_SMS_SENT_TIME_MILLIS));

        EntityStore.Builder builder = mSmsFetcher.fetchAll(nonSystemUserContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        List<EntityInternal> entities = store.getEntities();
        assertFalse(entities.isEmpty());
        assertEquals(EntityId.phoneNumber("9998887777"), entities.get(0).getCore().build().getId());
    }

    @Test
    public void testFetchAll_nonSystemUser_permissionDenied() {
        MockContentResolver callingResolver = new MockContentResolver();
        TestContext callingContext = new TestContext(callingResolver);
        mContext.setPermissionStatus(PackageManager.PERMISSION_GRANTED);
        callingContext.setPermissionStatus(PackageManager.PERMISSION_DENIED);

        RequestContext nonSystemUserContext =
                new RequestContext(
                        mContext,
                        callingContext,
                        Instant.ofEpochMilli(mNowMillis),
                        Collections.singleton(FeatureId.FEATURE_SMS_SENT_TIME_MILLIS));

        EntityStore.Builder builder = mSmsFetcher.fetchAll(nonSystemUserContext);
        assertNotNull(builder);

        EntityStore store = builder.build();
        assertTrue(store.getEntities().isEmpty());
    }
}
