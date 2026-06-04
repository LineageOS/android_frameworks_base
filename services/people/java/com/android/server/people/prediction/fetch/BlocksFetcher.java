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
import android.app.people.Constants;
import android.app.people.EntityId;
import android.app.people.Feature;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Binder;
import android.provider.BlockedNumberContract.BlockedNumbers;
import android.provider.BlockedNumberContract;
import android.util.ArraySet;
import android.util.Log;

import com.android.internal.annotations.VisibleForTesting;
import com.android.server.people.prediction.core.EntityInternal;
import com.android.server.people.prediction.core.EntityStore;
import com.android.server.people.prediction.core.RequestContext;
import com.android.server.people.prediction.utils.CursorUtils;
import com.android.server.people.prediction.utils.Normalizer;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;


/** Fetches blocked phone numbers. */
public class BlocksFetcher implements Fetcher {

    private static final String TAG = "BlocksFetcher";

    private static BlocksFetcher sInstance;

    private static final String[] PROJECTION = new String[] {
            BlockedNumbers.COLUMN_ORIGINAL_NUMBER,
            BlockedNumbers.COLUMN_E164_NUMBER
    };

    private final Context mContext;

    @VisibleForTesting
    BlocksFetcher(@NonNull Context context) {
        mContext = context;
    }

    @NonNull
    public static synchronized BlocksFetcher getInstance(@NonNull Context context) {
        if (sInstance == null) {
            sInstance = new BlocksFetcher(context);
        }
        return sInstance;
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
        Normalizer normalizer = Normalizer.getInstance(mContext);
        Set<String> targets = targetEntities.stream()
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
    private EntityStore.Builder fetchInternal(
            @NonNull RequestContext requestContext, @Nullable Set<String> targets) {
        EntityStore.Builder builder = new EntityStore.Builder();

        if (mContext.checkCallingOrSelfPermission(Manifest.permission.READ_BLOCKED_NUMBERS)
                != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "READ_BLOCKED_NUMBERS permission not granted.");
            return builder;
        }

        Context callingContext = requestContext.getCallingContext();
        try {
            if (!BlockedNumberContract.canCurrentUserBlockNumbers(callingContext)) {
                Log.w(TAG, "Current user cannot block numbers.");
                return builder;
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to check canCurrentUserBlockNumbers.", e);
            return builder;
        }

        if (!requestContext.getRequiredFeatures().contains(Constants.BLOCKS_IS_PHONE_BLOCKED)) {
            return builder;
        }

        Set<String> blockedNumbers = queryBlockedNumbers(callingContext);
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
    private Set<String> queryBlockedNumbers(@NonNull Context context) {
        Set<String> blockedNumbers = new ArraySet<>();
        Normalizer normalizer = Normalizer.getInstance(mContext);

        try (Cursor cursor = context.getContentResolver().query(
                BlockedNumbers.CONTENT_URI, PROJECTION, null, null, null)) {
            if (cursor == null) {
                Log.w(TAG, "Null cursor returned for blocked numbers.");
                return blockedNumbers;
            }
            while (cursor.moveToNext()) {
                String original = CursorUtils.getStringOrNull(
                        cursor, BlockedNumbers.COLUMN_ORIGINAL_NUMBER);
                String e164 = CursorUtils.getStringOrNull(
                        cursor, BlockedNumbers.COLUMN_E164_NUMBER);

                if (original != null) {
                    blockedNumbers.add(normalizer.normalizePhoneNumberOrUseRaw(original));
                }
                if (e164 != null) {
                    blockedNumbers.add(e164);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to query blocked numbers.", e);
            blockedNumbers.clear();
        }
        return blockedNumbers;
    }

    private void populateEntities(
            @NonNull Set<String> blockedNumbers,
            @NonNull EntityStore.Builder builder) {
        for (String number : blockedNumbers) {
            EntityId id = EntityId.phoneNumber(number);
            EntityInternal.Builder entityBuilder = new EntityInternal.Builder(id);
            entityBuilder.addOrMergeFeature(Constants.BLOCKS_IS_PHONE_BLOCKED,
                    Feature.booleanFeature(true));
            builder.addOrMergeEntity(entityBuilder.build());
        }
    }
}
