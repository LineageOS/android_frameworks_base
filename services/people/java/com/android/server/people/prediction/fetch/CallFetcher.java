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
import android.app.people.Constants;
import android.app.people.EntityId;
import android.app.people.Feature;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.provider.CallLog.Calls;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.LongArray;
import android.util.SparseArray;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;
import com.android.server.people.prediction.utils.CursorUtils;
import com.android.server.people.prediction.utils.Normalizer;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Fetcher implementation that retrieves Call Log data using ContentResolver and CursorUtils. */
public class CallFetcher implements Fetcher {

    private static final String TAG = "CallFetcher";
    private static final Duration DEFAULT_WINDOW = Duration.ofDays(30);
    private static final Duration DEFAULT_SAMPLE_INTERVAL = Duration.ofMinutes(5);
    private static final String[] PROJECTION =
            new String[] {Calls.NUMBER, Calls.DATE, Calls.DURATION, Calls.TYPE};

    private static CallFetcher sInstance;
    private final Context mSystemContext;

    private CallFetcher(Context systemContext) {
        mSystemContext = systemContext;
    }

    @NonNull
    public static synchronized CallFetcher getInstance(Context systemContext) {
        if (sInstance == null) {
            sInstance = new CallFetcher(systemContext);
        }
        return sInstance;
    }

    @VisibleForTesting
    static synchronized void resetInstance() {
        sInstance = null;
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
    private EntityStore.Builder fetchCalls(
            @NonNull RequestContext requestContext, @Nullable Set<String> phoneNumbers) {
        if (mSystemContext.checkCallingOrSelfPermission(Manifest.permission.READ_CALL_LOG)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "No permission to read call logs.");
            return new EntityStore.Builder();
        }

        Set<Integer> requiredFeatures = requestContext.getRequiredFeatures();
        if (requiredFeatures.isEmpty()) {
            return new EntityStore.Builder();
        }

        List<Integer> callLogTypes = new ArrayList<>();
        for (int featureId : requiredFeatures) {
            Integer type = toCallLogType(featureId);
            if (type != null) {
                callLogTypes.add(type);
            }
        }

        if (callLogTypes.isEmpty()) {
            return new EntityStore.Builder();
        }

        long endTime = requestContext.getRequestTime().toEpochMilli();
        long startTime = endTime - DEFAULT_WINDOW.toMillis();
        StringBuilder selection = new StringBuilder();
        selection.append(Calls.DATE).append(" >= ? AND ");
        selection.append(Calls.DATE).append(" < ? AND ");
        selection.append(Calls.TYPE).append(" IN (");
        selection.append(TextUtils.join(",", Collections.nCopies(callLogTypes.size(), "?")));
        selection.append(")");
        List<String> selectionArgs = new ArrayList<>();
        selectionArgs.add(String.valueOf(startTime));
        selectionArgs.add(String.valueOf(endTime));
        for (int type : callLogTypes) {
            selectionArgs.add(String.valueOf(type));
        }
        return queryAndProcess(
                requestContext,
                selection.toString(),
                selectionArgs.toArray(new String[0]),
                requiredFeatures,
                phoneNumbers);
    }

    /**
     * Queries the Call Log provider with the given selection and processes the result. It
     * accumulates timestamps per phone number and feature type, applying sampling for calls with
     * duration.
     */
    private EntityStore.Builder queryAndProcess(
            @NonNull RequestContext requestContext,
            String selection,
            String[] selectionArgs,
            Set<Integer> requiredFeatures,
            @Nullable Set<String> targetPhones) {
        EntityStore.Builder storeBuilder = new EntityStore.Builder();
        Normalizer normalizer = Normalizer.getInstance(mSystemContext);

        try (Cursor cursor =
                requestContext
                        .getCallingContext()
                        .getContentResolver()
                        .query(
                                Calls.CONTENT_URI,
                                PROJECTION,
                                selection,
                                selectionArgs,
                                Calls.DATE + " DESC")) {

            if (cursor == null) {
                return storeBuilder;
            }

            Map<String, SparseArray<LongArray>> candidateFeatures = new ArrayMap<>();
            Map<String, String> normalizedNumberCache = new ArrayMap<>();

            while (cursor.moveToNext()) {
                String number = CursorUtils.getStringOrNull(cursor, Calls.NUMBER);
                Long date = CursorUtils.getLongOrNull(cursor, Calls.DATE);
                Long duration = CursorUtils.getLongOrNull(cursor, Calls.DURATION);
                Integer type = CursorUtils.getIntOrNull(cursor, Calls.TYPE);

                if (number == null || date == null || type == null) {
                    continue;
                }

                if (targetPhones != null) {
                    String normalizedNumber =
                            normalizedNumberCache.computeIfAbsent(
                                    number,
                                    k -> {
                                        String norm = normalizer.normalizePhoneNumber(k);
                                        return norm != null ? norm : k;
                                    });
                    if (!targetPhones.contains(normalizedNumber)) {
                        continue;
                    }
                }

                if (duration == null) {
                    duration = 0L;
                }

                Integer featureId = toFeatureId(type);
                if (featureId == null || !requiredFeatures.contains(featureId)) {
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

            for (Map.Entry<String, SparseArray<LongArray>> entry : candidateFeatures.entrySet()) {
                String number = entry.getKey();
                SparseArray<LongArray> features = entry.getValue();

                EntityId entityId = EntityId.phoneNumber(number);
                EntityInternal.Builder entityBuilder = new EntityInternal.Builder(entityId);

                for (int i = 0; i < features.size(); i++) {
                    entityBuilder.addOrMergeFeature(
                            features.keyAt(i), Feature.longFeature(features.valueAt(i).toArray()));
                }
                storeBuilder.addOrMergeEntity(entityBuilder.build());
            }

        } catch (Exception e) {
            Log.e(TAG, "Failed to query Call Logs", e);
        }

        return storeBuilder;
    }

    /**
     * Samples a call event with duration into multiple discrete timestamps. If duration is longer
     * than the sample interval, it generates timestamps at regular intervals from the start time.
     */
    private LongArray sampleEventToTimestamps(
            Instant startTime, long durationSeconds, long sampleIntervalSeconds) {
        LongArray timestamps = new LongArray();
        if (sampleIntervalSeconds <= 0L) {
            timestamps.add(startTime.toEpochMilli());
            return timestamps;
        }

        // Cap duration to the retrieval window to prevent DoS via massive durations.
        long maxDurationSeconds = DEFAULT_WINDOW.getSeconds();
        // TODO: b/503391048 - Consider applying a lower bound to durationSeconds to avoid noise
        // from overly short calls.
        long effectiveDurationSeconds = Math.min(durationSeconds, maxDurationSeconds);

        long count = effectiveDurationSeconds / sampleIntervalSeconds;
        for (long i = 0; i <= count; i++) {
            timestamps.add(startTime.plusSeconds(i * sampleIntervalSeconds).toEpochMilli());
        }
        return timestamps;
    }

    private Integer toCallLogType(int featureId) {
        switch (featureId) {
            case Constants.CALL_DIALED_TIME_MILLIS:
                return Calls.OUTGOING_TYPE;
            case Constants.CALL_ANSWERED_TIME_MILLIS:
                return Calls.INCOMING_TYPE;
            default:
                return null;
        }
    }

    private Integer toFeatureId(int callLogType) {
        switch (callLogType) {
            case Calls.OUTGOING_TYPE:
                return Constants.CALL_DIALED_TIME_MILLIS;
            case Calls.INCOMING_TYPE:
                return Constants.CALL_ANSWERED_TIME_MILLIS;
            default:
                return null;
        }
    }
}
