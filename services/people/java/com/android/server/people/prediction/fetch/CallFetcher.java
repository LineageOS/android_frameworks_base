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
import android.app.people.EntityId;
import android.app.people.Feature;
import android.app.people.FeatureId;
import android.content.pm.PackageManager;
import android.provider.CallLog.Calls;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.LongArray;
import android.util.SparseArray;

import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;
import com.android.server.people.prediction.utils.Cursor;
import com.android.server.people.prediction.utils.Normalizer;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.Set;

/** Fetcher implementation that retrieves Call Log data using ContentResolver and CursorUtils. */
public final class CallFetcher implements Fetcher {
    private static final String TAG = "CallFetcher";

    private static final Duration DEFAULT_WINDOW = Duration.ofDays(30);
    private static final Duration DEFAULT_SAMPLE_INTERVAL = Duration.ofMinutes(5);
    private static final String[] PROJECTION =
            new String[] {Calls.NUMBER, Calls.DATE, Calls.DURATION, Calls.TYPE};
    private static final String SORT_ORDER = Calls.DATE + " DESC";

    private CallFetcher() {}

    private static final class FetcherHolder {
        static final CallFetcher INSTANCE = new CallFetcher();
    }

    @NonNull
    public static CallFetcher getInstance() {
        return FetcherHolder.INSTANCE;
    }

    @NonNull
    @Override
    public EntityStore.Builder fetchAll(@NonNull RequestContext requestContext) {
        return fetchCalls(requestContext, /* targetEntities= */ null);
    }

    @NonNull
    @Override
    public EntityStore.Builder fetchSpecific(
            @NonNull RequestContext requestContext, @NonNull Set<EntityId> targetEntities) {
        // TODO(b/513578283): centralize normalization of lookup keys.
        Set<String> phoneNumbers = new ArraySet<>();
        for (EntityId id : targetEntities) {
            if (id.getType() == EntityId.TYPE_PHONE_NUMBER) {
                phoneNumbers.add(id.getPhoneNumber());
            }
        }
        if (phoneNumbers.isEmpty()) {
            return new EntityStore.Builder();
        }
        return fetchCalls(requestContext, phoneNumbers);
    }

    /**
     * Common implementation for fetching calls, shared by {@link #fetchAll} and {@link
     * #fetchSpecific}. It builds the SQL selection and arguments based on requested features and
     * optional phone numbers.
     */
    private static EntityStore.Builder fetchCalls(
            @NonNull RequestContext requestContext, @Nullable Set<String> phoneNumbers) {
        if (requestContext.systemContext.checkCallingOrSelfPermission(
                        Manifest.permission.READ_CALL_LOG)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "No permission to read call logs.");
            return new EntityStore.Builder();
        }

        ArraySet<Integer> callLogTypes = new ArraySet<>();
        for (int featureId : requestContext.requiredFeatures) {
            Integer type = toCallLogType(featureId);
            if (type != null) {
                callLogTypes.add(type);
            }
        }
        if (callLogTypes.isEmpty()) {
            return new EntityStore.Builder();
        }

        long endTime = requestContext.requestTime.toEpochMilli();
        long startTime = endTime - DEFAULT_WINDOW.toMillis();
        StringBuilder selection = new StringBuilder();
        selection.append(Calls.DATE).append(" >= ? AND ");
        selection.append(Calls.DATE).append(" < ? AND ");
        selection.append(Calls.TYPE).append(" IN (");
        selection.append(TextUtils.join(",", Collections.nCopies(callLogTypes.size(), "?")));
        selection.append(")");
        String[] selectionArgs = new String[callLogTypes.size() + 2];
        selectionArgs[0] = String.valueOf(startTime);
        selectionArgs[1] = String.valueOf(endTime);
        for (int i = 0; i < callLogTypes.size(); i++) {
            selectionArgs[i + 2] = String.valueOf(callLogTypes.valueAt(i));
        }
        return queryAndProcess(requestContext, selection.toString(), selectionArgs, phoneNumbers);
    }

    /**
     * Queries the Call Log provider with the given selection and processes the result. It
     * accumulates timestamps per phone number and feature type, applying sampling for calls with
     * duration.
     */
    private static EntityStore.Builder queryAndProcess(
            @NonNull RequestContext requestContext,
            @NonNull String selection,
            @NonNull String[] selectionArgs,
            @Nullable Set<String> targetPhones) {
        EntityStore.Builder storeBuilder = new EntityStore.Builder();
        ArrayMap<String, SparseArray<LongArray>> candidateFeatures = new ArrayMap<>();
        Normalizer normalizer = Normalizer.getInstance(requestContext.systemContext);

        try (Cursor cursor =
                requestContext.queryAsCallingUser(
                        Calls.CONTENT_URI, PROJECTION, selection, selectionArgs, SORT_ORDER)) {
            if (cursor == null) {
                return storeBuilder;
            }

            Map<String, String> normalizedNumberCache = new ArrayMap<>();

            int typeIdx = cursor.getColumnIndexOrThrow(Calls.TYPE);
            int numberIdx = cursor.getColumnIndexOrThrow(Calls.NUMBER);
            int dateIdx = cursor.getColumnIndexOrThrow(Calls.DATE);
            int durationIdx = cursor.getColumnIndex(Calls.DURATION);
            while (cursor.moveToNext()) {
                String number = cursor.getStringOrNull(numberIdx);
                Long date = cursor.getLongOrNull(dateIdx);
                Long duration = cursor.getLongOrNull(durationIdx);
                Integer type = cursor.getIntOrNull(typeIdx);

                if (number == null || date == null || type == null) {
                    continue;
                }

                String normalizedNumber =
                        normalizedNumberCache.computeIfAbsent(
                                number, normalizer::normalizePhoneNumberOrUseRaw);
                if (targetPhones != null && !targetPhones.contains(normalizedNumber)) {
                    continue;
                }

                if (duration == null) {
                    duration = 0L;
                }

                Integer featureId = toFeatureId(type);
                if (featureId == null || !requestContext.requiredFeatures.contains(featureId)) {
                    continue;
                }

                SparseArray<LongArray> features =
                        candidateFeatures.computeIfAbsent(number, k -> new SparseArray<>());

                LongArray timestamps = features.get(featureId);
                if (timestamps == null) {
                    timestamps = new LongArray();
                    features.put(featureId, timestamps);
                }

                LongArray sampled =
                        sampleEventToTimestamps(
                                Instant.ofEpochMilli(date),
                                duration,
                                DEFAULT_SAMPLE_INTERVAL.getSeconds());
                timestamps.addAll(sampled);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to query Call Logs", e);
            return storeBuilder;
        }

        for (int i = 0; i < candidateFeatures.size(); i++) {
            String number = candidateFeatures.keyAt(i);
            SparseArray<LongArray> features = candidateFeatures.valueAt(i);

            EntityId entityId = EntityId.phoneNumber(number);
            EntityInternal.Builder entityBuilder = new EntityInternal.Builder(entityId);

            for (int j = 0; j < features.size(); j++) {
                entityBuilder.addOrMergeFeature(
                        features.keyAt(j), Feature.longFeature(features.valueAt(j).toArray()));
            }
            storeBuilder.addOrMergeEntity(entityBuilder.build());
        }
        return storeBuilder;
    }

    /**
     * Samples a call event with duration into multiple discrete timestamps. If duration is longer
     * than the sample interval, it generates timestamps at regular intervals from the start time.
     */
    private static LongArray sampleEventToTimestamps(
            Instant startTime, long durationSeconds, long sampleIntervalSeconds) {
        if (sampleIntervalSeconds <= 0L) {
            return LongArray.wrap(new long[] {startTime.toEpochMilli()});
        }

        // Cap duration to the retrieval window to prevent DoS via massive durations.
        long maxDurationSeconds = DEFAULT_WINDOW.getSeconds();
        // TODO: b/503391048 - Consider applying a lower bound to durationSeconds to avoid noise
        // from overly short calls.
        long effectiveDurationSeconds = Math.min(durationSeconds, maxDurationSeconds);

        int count = (int) (effectiveDurationSeconds / sampleIntervalSeconds);
        long[] timestamps = new long[count + 1];
        for (int i = 0; i <= count; i++) {
            timestamps[i] = startTime.plusSeconds(i * sampleIntervalSeconds).toEpochMilli();
        }
        return LongArray.wrap(timestamps);
    }

    private static Integer toCallLogType(int featureId) {
        return switch (featureId) {
            case FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS -> Calls.OUTGOING_TYPE;
            case FeatureId.FEATURE_CALL_ANSWERED_TIME_MILLIS -> Calls.INCOMING_TYPE;
            default -> null;
        };
    }

    private static Integer toFeatureId(int callLogType) {
        return switch (callLogType) {
            case Calls.OUTGOING_TYPE -> FeatureId.FEATURE_CALL_DIALED_TIME_MILLIS;
            case Calls.INCOMING_TYPE -> FeatureId.FEATURE_CALL_ANSWERED_TIME_MILLIS;
            default -> null;
        };
    }
}
