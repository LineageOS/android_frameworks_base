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

package com.android.server.privatecompute;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.privatecompute.AssistantQueryRequest;
import android.app.privatecompute.EgressRequest;
import android.os.Parcel;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ContextHintWrapper;
import android.util.Base64;
import android.util.Log;

import java.util.List;

/**
 * Utility helper methods for Egress Validation Service.
 * Handles compound session scoping, Base64 conversion, and hint serialization/deserialization.
 */
public final class EgressValidationUtils {
    private static final String TAG = "EgressValidationUtils";
    private static final String SCOPED_SESSION_ID_SEPARATOR = ":";

    private EgressValidationUtils() {}

    /**
     * Extracts the sessionId from an EgressRequest.
     */
    @Nullable
    public static String getSessionId(@NonNull EgressRequest<?> request) {
        if (request instanceof AssistantQueryRequest) {
            AssistantQueryRequest.Query query = ((AssistantQueryRequest) request).getQuery();
            if (query != null) {
                return query.getSessionId();
            }
        }
        return null;
    }

    /**
     * Generates a combined unique key for a session, scoping it by both userId and sessionId.
     */
    @NonNull
    public static String getSessionIdWithUid(@UserIdInt int userId, @NonNull String sessionId) {
        return userId + SCOPED_SESSION_ID_SEPARATOR + sessionId;
    }

    /**
     * Serializes a list of ContextHints into an array of Base64 encoded Strings.
     */
    @NonNull
    public static String[] serializeHintsToBase64(@NonNull List<ContextHint> hints) {
        if (hints.isEmpty()) {
            return new String[0];
        }
        String[] serialized = new String[hints.size()];
        for (int i = 0; i < hints.size(); i++) {
            byte[] bytes = fromContextHint(hints.get(i));
            if (bytes != null) {
                serialized[i] = Base64.encodeToString(bytes, Base64.NO_WRAP);
            } else {
                serialized[i] = "";
            }
        }
        return serialized;
    }

    /**
     * Serializes a ContextHint to a byte array using Parcelable marshalling.
     */
    @Nullable
    public static byte[] fromContextHint(@Nullable ContextHint hint) {
        if (hint == null) return null;
        Parcel p = Parcel.obtain();
        try {
            ContextHintWrapper wrapper = new ContextHintWrapper(hint);
            wrapper.writeToParcel(p, 0);
            return p.marshall();
        } catch (Exception e) {
            Log.e(TAG, "Failed to serialize hint. This hint will not be stored.", e);
            return null;
        } finally {
            p.recycle();
        }
    }

    /**
     * Deserializes a byte array to a ContextHint using Parcelable unmarshalling.
     */
    @Nullable
    public static ContextHint toContextHint(@Nullable byte[] bytes) {
        if (bytes == null) return null;
        Parcel p = Parcel.obtain();
        try {
            p.unmarshall(bytes, 0, bytes.length);
            p.setDataPosition(0);
            ContextHintWrapper wrapper = ContextHintWrapper.CREATOR.createFromParcel(p);
            return wrapper.getContextHint();
        } catch (Exception e) {
            Log.e(TAG, "Failed to deserialize hint.", e);
            return null;
        } finally {
            p.recycle();
        }
    }

}
