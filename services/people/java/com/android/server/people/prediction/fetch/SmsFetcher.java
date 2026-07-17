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
import android.os.UserHandle;
import android.provider.Telephony;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.IntArray;
import android.util.Log;
import android.util.LongArray;
import android.util.LongSparseArray;

import com.android.internal.content.SelectionBuilder;
import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;
import com.android.server.people.prediction.utils.Cursor;
import com.android.server.people.prediction.utils.Normalizer;
import com.google.android.mms.pdu.PduHeaders;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Fetcher implementation that retrieves SMS/MMS data using ContentResolver and CursorUtils. */
public final class SmsFetcher implements Fetcher {
    private static final String TAG = "SmsFetcher";

    private static final Duration MESSAGE_RETRIEVAL_WINDOW = Duration.ofDays(30);
    private static final String[] SMS_PROJECTION =
            new String[] {
                Telephony.Sms.ADDRESS, Telephony.Sms.DATE, Telephony.Sms.BODY, Telephony.Sms.TYPE
            };
    private static final String[] MMS_PROJECTION =
            new String[] {
                Telephony.Mms._ID,
                Telephony.Mms.DATE,
                Telephony.Mms.MESSAGE_BOX,
                Telephony.Mms.THREAD_ID
            };
    private static final String[] MMS_ADDR_PROJECTION =
            new String[] {Telephony.Mms.Addr.ADDRESS, Telephony.Mms.Addr.TYPE};
    private static final IntArray MMS_ADDR_TYPES =
            IntArray.wrap(new int[] {PduHeaders.TO, PduHeaders.CC, PduHeaders.BCC});
    private static final String SMS_SORT_ORDER = Telephony.Sms.DATE + " DESC";
    private static final String MMS_SORT_ORDER = Telephony.Mms.DATE + " DESC";

    private SmsFetcher() {}

    private static final class FetcherHolder {
        static final SmsFetcher INSTANCE = new SmsFetcher();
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
                        .filter(id -> id.getType() == EntityId.TYPE_PHONE_NUMBER)
                        .map(id -> normalizer.normalizePhoneNumberOrUseRaw(id.getPhoneNumber()))
                        .filter(java.util.Objects::nonNull)
                        .collect(Collectors.toSet());

        if (targets.isEmpty()) {
            return new EntityStore.Builder();
        }

        return fetchInternal(requestContext, targets);
    }

    @RequiresPermission(Manifest.permission.READ_SMS)
    private static EntityStore.Builder fetchInternal(
            @NonNull RequestContext requestContext, @Nullable Set<String> targets) {
        EntityStore.Builder builder = new EntityStore.Builder();

        if (requestContext.systemContext.checkCallingOrSelfPermission(Manifest.permission.READ_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "READ_SMS permission not granted.");
            return builder;
        }

        if (UserHandle.getCallingUserId() != UserHandle.USER_SYSTEM) {
            Log.w(TAG, "SmsFetcher only supports system user for now.");
            // TODO b/517177831: Support non-system users by relaying user handle.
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

    /**
     * Internal helper class for executing queries on SMS and MMS logs, mainly for holding structs
     * shared by functions to avoid passing them as arguments repeatedly.
     */
    private static final class QueryExecutor {
        private final RequestContext mRequestContext;
        private final Instant mStartTime;
        @Nullable private final Set<String> mTargetPhones;
        private final Normalizer mNormalizer;
        private final ArrayMap<EntityId, LongArray> mTimestampsMap = new ArrayMap<>();
        private final LongSparseArray<ArraySet<EntityId>> mCachedMmsPhones =
                new LongSparseArray<>();

        QueryExecutor(@NonNull RequestContext requestContext, @Nullable Set<String> targetPhones) {
            mRequestContext = requestContext;
            mStartTime = requestContext.requestTime.minus(MESSAGE_RETRIEVAL_WINDOW);
            mTargetPhones = targetPhones;
            mNormalizer = Normalizer.getInstance(requestContext.systemContext);
        }

        @NonNull
        ArrayMap<EntityId, LongArray> execute() {
            fetchSms();
            fetchMms();
            return mTimestampsMap;
        }

        private void fetchSms() {
            SelectionBuilder builder = new SelectionBuilder();
            builder.append(Telephony.Sms.DATE + " >= ?", mStartTime.toEpochMilli());
            builder.append(Telephony.Sms.TYPE + " = ?", Telephony.Sms.MESSAGE_TYPE_SENT);

            try (Cursor cursor =
                    mRequestContext.queryAsCallingUser(
                            Telephony.Sms.CONTENT_URI,
                            SMS_PROJECTION,
                            builder.getSelection(),
                            builder.getSelectionArgs(),
                            SMS_SORT_ORDER)) {
                if (cursor != null) {
                    processSmsCursor(cursor);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to query SMS", e);
            }
        }

        private void processSmsCursor(@NonNull Cursor cursor) {
            while (cursor.moveToNext()) {
                String address = cursor.getStringOrNull(Telephony.Sms.ADDRESS);
                Long date = cursor.getLongOrNull(Telephony.Sms.DATE);

                if (address != null && date != null) {
                    String normalizedAddress = mNormalizer.normalizePhoneNumberOrUseRaw(address);
                    if (mTargetPhones != null && !mTargetPhones.contains(normalizedAddress)) {
                        continue;
                    }
                    EntityId id = EntityId.phoneNumber(normalizedAddress);
                    mTimestampsMap.computeIfAbsent(id, k -> new LongArray()).add(date);
                }
            }
        }

        private void fetchMms() {
            Uri mmsUri = Telephony.Mms.CONTENT_URI;
            SelectionBuilder builder = new SelectionBuilder();
            builder.append(Telephony.Mms.DATE + " >= ?", mStartTime.getEpochSecond());
            builder.append(Telephony.Mms.MESSAGE_BOX + " = ?", Telephony.Mms.MESSAGE_BOX_SENT);

            try (Cursor cursor =
                    mRequestContext.queryAsCallingUser(
                            mmsUri,
                            MMS_PROJECTION,
                            builder.getSelection(),
                            builder.getSelectionArgs(),
                            MMS_SORT_ORDER)) {
                if (cursor != null) {
                    processMmsCursor(cursor);
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to query MMS", e);
            }
        }

        private void processMmsCursor(@NonNull Cursor cursor) {
            while (cursor.moveToNext()) {
                Long id = cursor.getLongOrNull(Telephony.Mms._ID);
                Long date = cursor.getLongOrNull(Telephony.Mms.DATE);
                Long threadId = cursor.getLongOrNull(Telephony.Mms.THREAD_ID);

                if (id != null && date != null) {
                    ArraySet<EntityId> entityIds = null;
                    if (threadId != null) {
                        entityIds = mCachedMmsPhones.get(threadId);
                    }

                    if (entityIds == null) {
                        entityIds = getMmsAddresses(id);
                        if (threadId != null && !entityIds.isEmpty()) {
                            mCachedMmsPhones.put(threadId, entityIds);
                        }
                    }

                    for (int i = 0; i < entityIds.size(); i++) {
                        EntityId entityId = entityIds.valueAt(i);
                        String address = entityId.getPhoneNumber();
                        String normalizedAddress =
                                mNormalizer.normalizePhoneNumberOrUseRaw(address);
                        if (mTargetPhones != null
                                && normalizedAddress != null
                                && !mTargetPhones.contains(normalizedAddress)) {
                            continue;
                        }
                        EntityId targetEntityId =
                                normalizedAddress != null
                                        ? EntityId.phoneNumber(normalizedAddress)
                                        : entityId;
                        mTimestampsMap
                                .computeIfAbsent(targetEntityId, k -> new LongArray())
                                .add(date * 1000L);
                    }
                }
            }
        }

        @NonNull
        private ArraySet<EntityId> getMmsAddresses(long mmsId) {
            ArraySet<EntityId> entityIds = new ArraySet<>();
            Uri addrUri = Telephony.Mms.Addr.getAddrUriForMessage(String.valueOf(mmsId));

            try (Cursor cursor =
                    mRequestContext.queryAsCallingUser(
                            addrUri,
                            MMS_ADDR_PROJECTION,
                            /* selection= */ null,
                            /* selectionArgs= */ null,
                            /* sortOrder= */ null)) {
                if (cursor != null) {
                    while (cursor.moveToNext()) {
                        String address = cursor.getStringOrNull(Telephony.Mms.Addr.ADDRESS);
                        Integer type = cursor.getIntOrNull(Telephony.Mms.Addr.TYPE);
                        if (type != null && MMS_ADDR_TYPES.contains(type) && address != null) {
                            entityIds.add(EntityId.phoneNumber(address));
                        }
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to query MMS address for ID: " + mmsId, e);
            }
            return entityIds;
        }
    }
}
