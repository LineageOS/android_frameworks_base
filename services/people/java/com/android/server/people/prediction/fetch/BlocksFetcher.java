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
import android.provider.BlockedNumberContract.BlockedNumbers;
import android.provider.BlockedNumberContract;
import android.util.ArraySet;
import android.util.Log;

import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;
import com.android.server.people.prediction.utils.Cursor;
import com.android.server.people.prediction.utils.Normalizer;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Fetches blocked phone numbers. */
public final class BlocksFetcher implements Fetcher {
    private static final String TAG = BlocksFetcher.class.getSimpleName();

    private static final String[] PROJECTION =
            new String[] {BlockedNumbers.COLUMN_ORIGINAL_NUMBER, BlockedNumbers.COLUMN_E164_NUMBER};

    private BlocksFetcher() {}

    private static final class FetcherHolder {
        static final BlocksFetcher INSTANCE = new BlocksFetcher();
    }

    @NonNull
    public static BlocksFetcher getInstance() {
        return FetcherHolder.INSTANCE;
    }

    @Override
    @NonNull
    @RequiresPermission(Manifest.permission.READ_BLOCKED_NUMBERS)
    public EntityStore.Builder fetchAll(@NonNull RequestContext requestContext) {
        return fetchInternal(requestContext, /* targets= */ null);
    }

    @Override
    @NonNull
    @RequiresPermission(Manifest.permission.READ_BLOCKED_NUMBERS)
    public EntityStore.Builder fetchSpecific(
            @NonNull RequestContext requestContext, @NonNull Set<EntityId> targetEntities) {
        // TODO(b/513578283): centralize normalization of lookup keys.
        Normalizer normalizer = Normalizer.getInstance(requestContext.systemContext);
        Set<String> targets =
                targetEntities.stream()
                        .filter(id -> id.getType() == EntityId.TYPE_PHONE_NUMBER)
                        .map(id -> normalizer.normalizePhoneNumberOrUseRaw(id.getPhoneNumber()))
                        .filter(Objects::nonNull)
                        .collect(Collectors.toCollection(ArraySet::new));

        if (targets.isEmpty()) {
            return new EntityStore.Builder();
        }

        return fetchInternal(requestContext, targets);
    }

    @NonNull
    @RequiresPermission(Manifest.permission.READ_BLOCKED_NUMBERS)
    private static EntityStore.Builder fetchInternal(
            @NonNull RequestContext requestContext, @Nullable Set<String> targets) {
        EntityStore.Builder builder = new EntityStore.Builder();

        if (requestContext.systemContext.checkCallingOrSelfPermission(
                        Manifest.permission.READ_BLOCKED_NUMBERS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "READ_BLOCKED_NUMBERS permission not granted.");
            return builder;
        }

        try {
            if (!BlockedNumberContract.canCurrentUserBlockNumbers(requestContext.callingContext)) {
                Log.w(TAG, "Current user cannot block numbers.");
                return builder;
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to check canCurrentUserBlockNumbers.", e);
            return builder;
        }

        if (!requestContext.requiredFeatures.contains(FeatureId.FEATURE_BLOCKS_IS_PHONE_BLOCKED)) {
            return builder;
        }

        ArraySet<String> blockedNumbers = queryBlockedNumbers(requestContext);
        if (blockedNumbers.isEmpty()) {
            return builder;
        }

        if (targets != null) {
            blockedNumbers.retainAll(targets);
        }

        populateEntities(blockedNumbers, builder);

        return builder;
    }

    @NonNull
    private static ArraySet<String> queryBlockedNumbers(@NonNull RequestContext requestContext) {
        Normalizer normalizer = Normalizer.getInstance(requestContext.systemContext);

        try (Cursor cursor =
                requestContext.queryAsCallingUser(
                        BlockedNumbers.CONTENT_URI,
                        PROJECTION,
                        /* selection= */ null,
                        /* selectionArgs= */ null,
                        /* sortOrder= */ null)) {
            if (cursor == null) {
                Log.w(TAG, "Null cursor returned for blocked numbers.");
                return new ArraySet<>();
            }

            ArraySet<String> blockedNumbers = new ArraySet<>();
            while (cursor.moveToNext()) {
                String original = cursor.getStringOrNull(BlockedNumbers.COLUMN_ORIGINAL_NUMBER);
                String e164 = cursor.getStringOrNull(BlockedNumbers.COLUMN_E164_NUMBER);
                if (original != null && !original.isEmpty()) {
                    blockedNumbers.add(normalizer.normalizePhoneNumberOrUseRaw(original));
                }
                if (e164 != null && !e164.isEmpty()) {
                    blockedNumbers.add(e164);
                }
            }
            return blockedNumbers;
        } catch (Exception e) {
            Log.e(TAG, "Failed to query blocked numbers.", e);
            return new ArraySet<>();
        }
    }

    private static void populateEntities(
            @NonNull ArraySet<String> blockedNumbers, @NonNull EntityStore.Builder builder) {
        for (int i = 0; i < blockedNumbers.size(); i++) {
            EntityId id = EntityId.phoneNumber(blockedNumbers.valueAt(i));
            EntityInternal.Builder entityBuilder = new EntityInternal.Builder(id);
            entityBuilder.addOrMergeFeature(
                    FeatureId.FEATURE_BLOCKS_IS_PHONE_BLOCKED, Feature.TRUE);
            builder.addOrMergeEntity(entityBuilder.build());
        }
    }
}
