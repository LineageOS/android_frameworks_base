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

package com.android.server.people.prediction.linkage;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.people.EntityId;
import android.content.pm.ShortcutId;
import android.content.pm.UserPackage;
import android.util.ArrayMap;
import android.util.LongSparseArray;
import android.util.Slog;
import android.util.SparseArray;

import java.util.Map;

/** Private cache to de-duplicate {@link EntityId} instances during cluster construction. */
/* package */ final class EntityIdCache {

    private static final String TAG = "EntityIdCache";

    private final int mUserId;

    // Cache for Contact IDs (contactId -> EntityId).
    private final LongSparseArray<EntityId> mContactIds = new LongSparseArray<>();

    // Nested cache (appPackage -> shortcutId -> EntityId).
    private final Map<String, Map<String, EntityId>> mShortcutIds = new ArrayMap<>();

    // Nested cache (fieldType -> value -> EntityId).
    private final SparseArray<Map<String, EntityId>> mFieldIds = new SparseArray<>();

    // Cache for App Package IDs.
    private final Map<String, EntityId> mAppIds = new ArrayMap<>();

    /* package */ EntityIdCache(int userId) {
        mUserId = userId;
    }

    /* package */ EntityId getContactId(long contactId) {
        EntityId cached = mContactIds.get(contactId);
        if (cached == null) {
            cached = EntityId.contactId(contactId);
            mContactIds.put(contactId, cached);
        }
        return cached;
    }

    /* package */ EntityId getShortcutId(@NonNull String appPackage, @NonNull String shortcutId) {
        Map<String, EntityId> packageShortcuts =
                mShortcutIds.computeIfAbsent(appPackage, k -> new ArrayMap<>());
        return packageShortcuts.computeIfAbsent(
                shortcutId,
                sId -> {
                    ShortcutId shortcutIdObj =
                            new ShortcutId(UserPackage.of(mUserId, appPackage), shortcutId);
                    return EntityId.shortcutId(shortcutIdObj);
                });
    }

    /* package */ EntityId getAppPackageId(@NonNull String appPackage) {
        return mAppIds.computeIfAbsent(
                appPackage,
                pkg -> {
                    UserPackage userPkg = UserPackage.of(mUserId, appPackage);
                    return EntityId.userPackage(userPkg);
                });
    }

    @Nullable /* package */ EntityId getFieldId(int type, @NonNull String value) {
        Map<String, EntityId> typeFields = mFieldIds.get(type);
        if (typeFields == null) {
            typeFields = new ArrayMap<>();
            mFieldIds.put(type, typeFields);
        }
        return typeFields.computeIfAbsent(
                value,
                val ->
                        switch (type) {
                            case EntityId.TYPE_NAME -> EntityId.name(val);
                            case EntityId.TYPE_EMAIL_ADDRESS -> EntityId.emailAddress(val);
                            case EntityId.TYPE_PHONE_NUMBER -> EntityId.phoneNumber(val);
                            default -> {
                                Slog.w(TAG, "Unsupported field type: " + type);
                                yield null;
                            }
                        });
    }
}
