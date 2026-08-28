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
import android.os.BaseBundle;
import android.os.Parcel;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ContextHintWrapper;
import android.util.Log;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Utility helper methods for Egress Validation Service.
 * Handles compound session scoping, Base64 conversion, and hint serialization/deserialization.
 */
public final class EgressValidationUtils {
    private static final String TAG = "EgressValidationUtils";
    private static final String SCOPED_SESSION_ID_SEPARATOR = ":";
    private static final String FIELD_SEPARATOR = ".";
    private static final String ARRAY_OPEN = "[";
    private static final String ARRAY_CLOSE = "]";
    private static final String STRUCT_OPEN = "{";
    private static final String STRUCT_CLOSE = "}";
    private static final String FIELD_DELIMITER = ", ";
    private static final String KEY_VALUE_SEPARATOR = "=\"";
    private static final String QUOTE = "\"";
    private static final String NULL_STRING = "null";

    private static final int MAX_FLATTEN_DEPTH = 5;
    private static final int MAX_FIELDS_LIMIT = 1000;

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
     * Serializes a list of ContextHints into an array of readable flattened strings.
     */
    @NonNull
    public static String[] serializeHintsToStrings(@NonNull List<ContextHint> hints) {
        if (hints.isEmpty()) {
            return new String[0];
        }
        String[] serialized = new String[hints.size()];
        for (int i = 0; i < hints.size(); i++) {
            ContextHint hint = hints.get(i);
            if (hint == null) {
                serialized[i] = NULL_STRING;
                continue;
            }
            Map<String, String> fields = extractFlattenedFields(hint);
            if (hint.getHintTypeName() != null) {
                fields.put("HintTypeName", hint.getHintTypeName());
            }
            if (hint.getSourcePackageName() != null) {
                fields.put("SourcePackageName", hint.getSourcePackageName());
            }
            if (hint.getHintId() != null) {
                fields.put("HintId", hint.getHintId().toString());
            }
            fields.put("CreationTimeMillis", String.valueOf(hint.getCreationTimeMillis()));
            if (hint.getPublishingPackage() != null) {
                fields.put("PublishingPackage", hint.getPublishingPackage());
            }
            serialized[i] = formatFieldsToString(hint.getClass().getSimpleName(), fields);
        }
        return serialized;
    }

    /**
     * Extracts all fields, arrays, and bundle keys into a flattened key-value map.
     */
    @NonNull
    public static Map<String, String> extractFlattenedFields(@Nullable Object rootObj) {
        if (rootObj == null) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, String> result = new LinkedHashMap<>();
            Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            int[] fieldsProcessed = new int[1];
            extractFieldsInternal(rootObj, "", result, visited, fieldsProcessed, 0);
            return result;
        } catch (Exception e) {
            Log.w(TAG, "Failed to extract flattened fields from object", e);
            return new LinkedHashMap<>();
        }
    }

    private static void extractFieldsInternal(
            @Nullable Object obj,
            @NonNull String prefix,
            @NonNull Map<String, String> result,
            @NonNull Set<Object> visited,
            @NonNull int[] fieldsProcessed,
            int depth) {
        if (obj == null
                || depth > MAX_FLATTEN_DEPTH
                || fieldsProcessed[0] >= MAX_FIELDS_LIMIT
                || !visited.add(obj)) {
            return;
        }

        // 1. Handle Android BaseBundle (Bundle / PersistableBundle)
        if (obj instanceof BaseBundle) {
            BaseBundle bundle = (BaseBundle) obj;
            for (String key : bundle.keySet()) {
                if (fieldsProcessed[0]++ >= MAX_FIELDS_LIMIT) {
                    break;
                }
                try {
                    Object val = bundle.get(key);
                    if (val == null) continue;
                    String fullKey = prefix.isEmpty() ? key : prefix + FIELD_SEPARATOR + key;
                    processValue(val, fullKey, result, visited, fieldsProcessed, depth);
                } catch (RuntimeException e) {
                    Log.w(TAG, "Failed to unparcel key " + key + " in BaseBundle", e);
                }
            }
            return;
        }

        // 2. Handle Arrays (Primitive and Object arrays)
        if (obj.getClass().isArray()) {
            int length = Array.getLength(obj);
            for (int i = 0; i < length; i++) {
                if (fieldsProcessed[0]++ >= MAX_FIELDS_LIMIT) {
                    break;
                }
                Object elem = Array.get(obj, i);
                if (elem == null) continue;
                String elemKey = prefix + ARRAY_OPEN + i + ARRAY_CLOSE;
                processValue(elem, elemKey, result, visited, fieldsProcessed, depth);
            }
            return;
        }

        // 3. Handle Iterables and Collections (List, Set, Queue, etc.)
        if (obj instanceof Iterable<?>) {
            int i = 0;
            for (Object elem : (Iterable<?>) obj) {
                if (fieldsProcessed[0]++ >= MAX_FIELDS_LIMIT) {
                    break;
                }
                if (elem != null) {
                    String elemKey = prefix + ARRAY_OPEN + i + ARRAY_CLOSE;
                    processValue(elem, elemKey, result, visited, fieldsProcessed, depth);
                }
                i++;
            }
            return;
        }

        // 4. Handle Maps (HashMap, LinkedHashMap, ArrayMap, ConcurrentMap, etc.)
        if (obj instanceof Map<?, ?>) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) obj).entrySet()) {
                if (fieldsProcessed[0]++ >= MAX_FIELDS_LIMIT) {
                    break;
                }
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                if (!isPrimitiveOrSimple(entry.getKey().getClass())) {
                    continue;
                }
                String entryKey = prefix.isEmpty()
                        ? String.valueOf(entry.getKey())
                        : prefix + FIELD_SEPARATOR + entry.getKey();
                processValue(
                        entry.getValue(), entryKey, result, visited, fieldsProcessed, depth);
            }
            return;
        }

        // 5. Inspect Declared Fields (stopping at ContextHint and Object)
        Class<?> clazz = obj.getClass();
        while (clazz != null && clazz != Object.class && clazz != ContextHint.class) {
            if (fieldsProcessed[0] >= MAX_FIELDS_LIMIT) {
                break;
            }
            Field[] fields = clazz.getDeclaredFields();
            for (Field field : fields) {
                if (fieldsProcessed[0]++ >= MAX_FIELDS_LIMIT) {
                    break;
                }
                if (Modifier.isStatic(field.getModifiers())
                        || Modifier.isTransient(field.getModifiers())
                        || field.isSynthetic()) {
                    continue;
                }

                field.setAccessible(true);
                try {
                    Object val = field.get(obj);
                    if (val == null) continue;

                    String fieldName = field.getName();
                    String keyName = prefix.isEmpty()
                            ? fieldName
                            : prefix + FIELD_SEPARATOR + fieldName;
                    processValue(val, keyName, result, visited, fieldsProcessed, depth);
                } catch (IllegalAccessException ignored) {
                }
            }
            clazz = clazz.getSuperclass();
        }
    }

    private static void processValue(
            @NonNull Object val,
            @NonNull String keyName,
            @NonNull Map<String, String> result,
            @NonNull Set<Object> visited,
            @NonNull int[] fieldsProcessed,
            int depth) {
        if (isPrimitiveOrSimple(val.getClass())) {
            result.put(keyName, String.valueOf(val));
        } else {
            extractFieldsInternal(val, keyName, result, visited, fieldsProcessed, depth + 1);
        }
    }

    private static boolean isPrimitiveOrSimple(Class<?> clazz) {
        return clazz.isPrimitive()
                || Number.class.isAssignableFrom(clazz)
                || Boolean.class.isAssignableFrom(clazz)
                || Character.class.isAssignableFrom(clazz)
                || CharSequence.class.isAssignableFrom(clazz)
                || clazz.isEnum()
                || java.util.UUID.class.isAssignableFrom(clazz)
                || java.time.temporal.Temporal.class.isAssignableFrom(clazz);
    }

    private static String formatFieldsToString(String className, Map<String, String> fields) {
        StringBuilder sb = new StringBuilder();
        sb.append(className).append(STRUCT_OPEN);
        boolean first = true;
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            if (!first) {
                sb.append(FIELD_DELIMITER);
            }
            first = false;
            String value = entry.getValue();
            sb.append(entry.getKey()).append(KEY_VALUE_SEPARATOR).append(value)
                    .append(QUOTE);
        }
        sb.append(STRUCT_CLOSE);
        return sb.toString();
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
