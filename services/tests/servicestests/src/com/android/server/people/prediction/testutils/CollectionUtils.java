/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.people.prediction.testutils;

import android.util.ArrayMap;
import android.util.ArraySet;

import java.util.Map;
import java.util.Set;

public final class CollectionUtils {

    public static <T> ArraySet<T> arraySetOf(T... values) {
        return new ArraySet<T>(Set.of(values));
    }

    public static <K, V> ArrayMap<K, V> arrayMapOf(K k, V v) {
        ArrayMap<K, V> map = new ArrayMap<>();
        map.put(k, v);
        return map;
    }

    public static <K, V> ArrayMap<K, V> arrayMapOf(K k1, V v1, K k2, V v2) {
        ArrayMap<K, V> map = new ArrayMap<>();
        map.put(k1, v1);
        map.put(k2, v2);
        return map;
    }

    public static <K, V> ArrayMap<K, V> arrayMapOf(K k1, V v1, K k2, V v2, K k3, V v3) {
        ArrayMap<K, V> map = new ArrayMap<>();
        map.put(k1, v1);
        map.put(k2, v2);
        map.put(k3, v3);
        return map;
    }

    private CollectionUtils() {}
}
