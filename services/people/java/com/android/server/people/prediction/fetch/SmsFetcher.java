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

import android.Manifest;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.app.people.EntityId;
import android.app.people.Feature;
import android.app.people.FeatureId;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Telephony.CanonicalAddressesColumns;
import android.provider.Telephony.Mms;
import android.provider.Telephony.MmsSms;
import android.provider.Telephony.Sms;
import android.provider.Telephony.Threads;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.LongArray;
import android.util.LongSparseArray;

import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;
import com.android.server.people.prediction.utils.Cursor;
import com.android.server.people.prediction.utils.CursorUtils;
import com.android.server.people.prediction.utils.Normalizer;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/** Fetcher implementation that retrieves SMS/MMS data using ContentResolver and CursorUtils. */
public final class SmsFetcher implements Fetcher {
    private static final String TAG = SmsFetcher.class.getSimpleName();

    private static final String TRANSPORT_TYPE_SMS = "sms";
    private static final String TRANSPORT_TYPE_MMS = "mms";
    private static final String COLUMN_NORMALIZED_DATE = "normalized_date";
    private static final String MESSAGE_SORT_ORDER = COLUMN_NORMALIZED_DATE + " DESC";

    private static final String[] THREADS_PROJECTION =
            new String[] {Threads._ID, Threads.RECIPIENT_IDS};
    private static final String[] CANONICAL_ADDRESSES_PROJECTION =
            new String[] {CanonicalAddressesColumns._ID, CanonicalAddressesColumns.ADDRESS};
    private static final String[] COMPLETE_CONVERSATIONS_PROJECTION =
            new String[] {
                Mms.THREAD_ID, Mms.DATE, MmsSms.TYPE_DISCRIMINATOR_COLUMN, Sms.TYPE, Mms.MESSAGE_BOX
            };

    private static final Uri CANONICAL_ADDRESSES_URI =
            Uri.withAppendedPath(MmsSms.CONTENT_URI, "canonical-addresses");
    private static final Uri COMPLETE_CONVERSATIONS_URI =
            Uri.withAppendedPath(MmsSms.CONTENT_URI, "complete-conversations");

    private static final Duration MESSAGE_RETRIEVAL_WINDOW = Duration.ofDays(30);

    private SmsFetcher() {}

    private static final class FetcherHolder {
        @NonNull static final SmsFetcher INSTANCE = new SmsFetcher();
    }

    @NonNull
    public static SmsFetcher getInstance() {
        return FetcherHolder.INSTANCE;
    }

    @Override
    @NonNull
    @RequiresPermission(Manifest.permission.READ_SMS)
    public EntityStore.Builder fetchAll(@NonNull RequestContext requestContext) {
        return fetchInternal(requestContext, /* targets= */ null);
    }

    @Override
    @NonNull
    @RequiresPermission(Manifest.permission.READ_SMS)
    public EntityStore.Builder fetchSpecific(
            @NonNull RequestContext requestContext, @NonNull Set<EntityId> targetEntities) {
        // TODO(b/513578283): centralize normalization of lookup keys.
        Normalizer normalizer = Normalizer.getInstance(requestContext.systemContext);
        Set<String> targets =
                targetEntities.stream()
                        .filter(id -> id != null && id.getType() == EntityId.TYPE_PHONE_NUMBER)
                        .map(id -> normalizer.normalizePhoneNumberOrUseRaw(id.getPhoneNumber()))
                        .filter(Objects::nonNull)
                        .collect(Collectors.toCollection(ArraySet::new));

        if (targets.isEmpty()) {
            return new EntityStore.Builder();
        }

        return fetchInternal(requestContext, targets);
    }

    @NonNull
    @RequiresPermission(Manifest.permission.READ_SMS)
    private static EntityStore.Builder fetchInternal(
            @NonNull RequestContext requestContext, @Nullable Set<String> targets) {
        EntityStore.Builder builder = new EntityStore.Builder();

        if (requestContext.callingContext.checkCallingOrSelfPermission(Manifest.permission.READ_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "READ_SMS permission not granted.");
            return builder;
        }

        if (!requestContext.requiredFeatures.contains(FeatureId.FEATURE_SMS_SENT_TIME_MILLIS)) {
            return builder;
        }

        QueryExecutor executor = new QueryExecutor(requestContext, targets);
        populateEntities(executor.execute(), builder);

        return builder;
    }

    private static void populateEntities(
            @NonNull ArrayMap<EntityId, LongArray> timestampsMap,
            @NonNull EntityStore.Builder builder) {
        for (int i = 0; i < timestampsMap.size(); i++) {
            EntityId id = timestampsMap.keyAt(i);
            LongArray timestamps = timestampsMap.valueAt(i);

            EntityInternal.Builder entityBuilder = new EntityInternal.Builder(id);
            long[] timestampsArray = new long[timestamps.size()];
            for (int j = 0; j < timestamps.size(); j++) {
                timestampsArray[j] = timestamps.get(j);
            }
            entityBuilder.addOrMergeFeature(
                    FeatureId.FEATURE_SMS_SENT_TIME_MILLIS, Feature.longFeature(timestampsArray));

            builder.addOrMergeEntity(entityBuilder.build());
        }
    }

    private static final class QueryExecutor {
        @NonNull private final RequestContext mRequestContext;
        @NonNull private final Instant mStartTime;
        @NonNull private final Instant mEndTime;
        @Nullable private final Set<String> mTargetPhones;
        @NonNull private final Normalizer mNormalizer;
        @NonNull private final ArrayMap<EntityId, LongArray> mTimestampsMap = new ArrayMap<>();

        QueryExecutor(@NonNull RequestContext requestContext, @Nullable Set<String> targetPhones) {
            mRequestContext = requestContext;
            mStartTime = requestContext.requestTime.minus(MESSAGE_RETRIEVAL_WINDOW);
            mEndTime = requestContext.requestTime;
            mTargetPhones = targetPhones;
            mNormalizer = Normalizer.getInstance(requestContext.systemContext);
        }

        @NonNull
        ArrayMap<EntityId, LongArray> execute() {
            LongSparseArray<ArraySet<Long>> threadToRecipientIdsMap = getActiveThreads();
            if (threadToRecipientIdsMap.size() == 0) {
                return mTimestampsMap;
            }

            ArraySet<Long> uniqueIds = new ArraySet<>();
            for (int i = 0; i < threadToRecipientIdsMap.size(); i++) {
                ArraySet<Long> recipientIds = threadToRecipientIdsMap.valueAt(i);
                for (int j = 0; j < recipientIds.size(); j++) {
                    uniqueIds.add(recipientIds.valueAt(j));
                }
            }

            LongSparseArray<EntityId> recipientIdToPhoneMap = resolveAddresses(uniqueIds);

            LongSparseArray<ArraySet<EntityId>> threadToPhoneEntitiesMap = new LongSparseArray<>();
            for (int i = 0; i < threadToRecipientIdsMap.size(); i++) {
                long threadId = threadToRecipientIdsMap.keyAt(i);
                ArraySet<Long> recipientIds = threadToRecipientIdsMap.valueAt(i);
                ArraySet<EntityId> phoneEntities = new ArraySet<>();
                for (int j = 0; j < recipientIds.size(); j++) {
                    EntityId id = recipientIdToPhoneMap.get(recipientIds.valueAt(j));
                    if (id != null
                            && (mTargetPhones == null
                                    || mTargetPhones.contains(id.getPhoneNumber()))) {
                        phoneEntities.add(id);
                    }
                }
                if (!phoneEntities.isEmpty()) {
                    threadToPhoneEntitiesMap.append(threadId, phoneEntities);
                }
            }

            if (threadToPhoneEntitiesMap.size() == 0) {
                return mTimestampsMap;
            }

            fetchMessagesInBulk(threadToPhoneEntitiesMap);

            return mTimestampsMap;
        }

        @NonNull
        private LongSparseArray<ArraySet<Long>> getActiveThreads() {
            LongSparseArray<ArraySet<Long>> threadToRecipientIdsMap = new LongSparseArray<>();
            Uri uri =
                    MmsSms.CONTENT_CONVERSATIONS_URI
                            .buildUpon()
                            .appendQueryParameter("simple", "true")
                            .build();
            String selection = Threads.DATE + " >= ? AND " + Threads.DATE + " < ?";
            String[] selectionArgs =
                    new String[] {
                        String.valueOf(mStartTime.toEpochMilli()),
                        String.valueOf(mEndTime.toEpochMilli())
                    };

            try (Cursor cursor =
                    mRequestContext.queryAsCallingUser(
                            uri,
                            THREADS_PROJECTION,
                            selection,
                            selectionArgs,
                            /* sortOrder= */ null)) {
                if (cursor == null) {
                    return threadToRecipientIdsMap;
                }
                int threadIdIdx = cursor.getColumnIndexOrThrow(Threads._ID);
                int recipientIdsIdx = cursor.getColumnIndexOrThrow(Threads.RECIPIENT_IDS);
                while (cursor.moveToNext()) {
                    long threadId = cursor.getLong(threadIdIdx);
                    String recipientIdsStr = cursor.getString(recipientIdsIdx);
                    if (TextUtils.isEmpty(recipientIdsStr)) {
                        continue;
                    }
                    ArraySet<Long> recipientIds = new ArraySet<>();
                    boolean validThread = true;
                    for (String idStr : recipientIdsStr.split("\\s+")) {
                        if (idStr.isEmpty()) {
                            continue;
                        }
                        try {
                            recipientIds.add(Long.parseLong(idStr));
                        } catch (NumberFormatException e) {
                            Log.e(TAG, "Failed to parse recipient ID.", e);
                            validThread = false;
                            break;
                        }
                    }
                    if (validThread && !recipientIds.isEmpty()) {
                        threadToRecipientIdsMap.put(threadId, recipientIds);
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to query active threads", e);
            }
            return threadToRecipientIdsMap;
        }

        @NonNull
        private LongSparseArray<EntityId> resolveAddresses(@NonNull ArraySet<Long> recipientIds) {
            LongSparseArray<EntityId> recipientIdToPhoneMap = new LongSparseArray<>();
            if (recipientIds.size() == 0) {
                return recipientIdToPhoneMap;
            }

            LongArray idsArray = new LongArray(recipientIds.size());
            for (int i = 0; i < recipientIds.size(); i++) {
                idsArray.add(recipientIds.valueAt(i));
            }

            for (LongArray batch : CursorUtils.partition(idsArray)) {
                String selection = buildInClause(CanonicalAddressesColumns._ID, batch);

                try (Cursor cursor =
                        mRequestContext.queryAsCallingUser(
                                CANONICAL_ADDRESSES_URI,
                                CANONICAL_ADDRESSES_PROJECTION,
                                selection,
                                /* selectionArgs= */ null,
                                /* sortOrder= */ null)) {
                    if (cursor == null) {
                        continue;
                    }
                    int idIdx = cursor.getColumnIndexOrThrow(CanonicalAddressesColumns._ID);
                    int addressIdx =
                            cursor.getColumnIndexOrThrow(CanonicalAddressesColumns.ADDRESS);
                    while (cursor.moveToNext()) {
                        long id = cursor.getLong(idIdx);
                        String address = cursor.getString(addressIdx);
                        if (TextUtils.isEmpty(address)) {
                            continue;
                        }
                        String normalized = mNormalizer.normalizePhoneNumberOrUseRaw(address);
                        recipientIdToPhoneMap.put(id, EntityId.phoneNumber(normalized));
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Failed to query canonical addresses", e);
                }
            }
            return recipientIdToPhoneMap;
        }

        private void fetchMessagesInBulk(
                @NonNull LongSparseArray<ArraySet<EntityId>> threadToPhoneEntitiesMap) {
            LongArray threadIds = new LongArray(threadToPhoneEntitiesMap.size());
            for (int i = 0; i < threadToPhoneEntitiesMap.size(); i++) {
                threadIds.add(threadToPhoneEntitiesMap.keyAt(i));
            }

            for (LongArray batch : CursorUtils.partition(threadIds)) {
                String dateClause =
                        COLUMN_NORMALIZED_DATE
                                + " >= "
                                + mStartTime.toEpochMilli()
                                + " AND "
                                + COLUMN_NORMALIZED_DATE
                                + " < "
                                + mEndTime.toEpochMilli();
                String smsClause =
                        MmsSms.TYPE_DISCRIMINATOR_COLUMN
                                + " = '"
                                + TRANSPORT_TYPE_SMS
                                + "' AND "
                                + Sms.TYPE
                                + " = "
                                + Sms.MESSAGE_TYPE_SENT;
                String mmsClause =
                        MmsSms.TYPE_DISCRIMINATOR_COLUMN
                                + " = '"
                                + TRANSPORT_TYPE_MMS
                                + "' AND "
                                + Mms.MESSAGE_BOX
                                + " = "
                                + Mms.MESSAGE_BOX_SENT;
                String threadClause = buildInClause(Mms.THREAD_ID, batch);

                String selection =
                        dateClause
                                + " AND ("
                                + smsClause
                                + " OR "
                                + mmsClause
                                + ") AND "
                                + threadClause;

                try (Cursor cursor =
                        mRequestContext.queryAsCallingUser(
                                COMPLETE_CONVERSATIONS_URI,
                                COMPLETE_CONVERSATIONS_PROJECTION,
                                selection,
                                /* selectionArgs= */ null,
                                MESSAGE_SORT_ORDER)) {
                    if (cursor != null) {
                        processMergedCursor(cursor, threadToPhoneEntitiesMap);
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Failed to query merged messages in bulk", e);
                }
            }
        }

        private void processMergedCursor(
                @NonNull Cursor cursor,
                @NonNull LongSparseArray<ArraySet<EntityId>> threadToPhoneEntitiesMap) {
            int threadIdIdx = cursor.getColumnIndexOrThrow(Mms.THREAD_ID);
            int dateIdx = cursor.getColumnIndexOrThrow(Mms.DATE);
            int transportTypeIdx = cursor.getColumnIndexOrThrow(MmsSms.TYPE_DISCRIMINATOR_COLUMN);
            int smsTypeIdx = cursor.getColumnIndexOrThrow(Sms.TYPE);
            int mmsBoxIdx = cursor.getColumnIndexOrThrow(Mms.MESSAGE_BOX);

            while (cursor.moveToNext()) {
                long threadId = cursor.getLong(threadIdIdx);
                long date = cursor.getLong(dateIdx);
                String transportType = cursor.getString(transportTypeIdx);

                if (transportType == null) {
                    continue;
                }

                switch (transportType) {
                    case TRANSPORT_TYPE_SMS -> {
                        int type = cursor.getInt(smsTypeIdx);
                        if (type != Sms.MESSAGE_TYPE_SENT) {
                            continue;
                        }
                    }
                    case TRANSPORT_TYPE_MMS -> {
                        int msgBox = cursor.getInt(mmsBoxIdx);
                        if (msgBox != Mms.MESSAGE_BOX_SENT) {
                            continue;
                        }
                        date = TimeUnit.SECONDS.toMillis(date);
                    }
                    default -> {
                        continue;
                    }
                }

                ArraySet<EntityId> recipientEntities = threadToPhoneEntitiesMap.get(threadId);
                if (recipientEntities != null) {
                    for (int i = 0; i < recipientEntities.size(); i++) {
                        mTimestampsMap
                                .computeIfAbsent(recipientEntities.valueAt(i), k -> new LongArray())
                                .add(date);
                    }
                }
            }
        }

        @NonNull
        private static String buildInClause(@NonNull String column, @NonNull LongArray ids) {
            StringBuilder sb = new StringBuilder();
            sb.append(column).append(" IN (");
            for (int i = 0; i < ids.size(); i++) {
                sb.append(ids.get(i));
                if (i < ids.size() - 1) {
                    sb.append(",");
                }
            }
            sb.append(")");
            return sb.toString();
        }
    }
}
