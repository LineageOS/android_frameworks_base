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

package com.android.server.people.prediction.utils;

import android.annotation.NonNull;
import android.util.LongArray;

import java.util.ArrayList;
import java.util.List;

/** Utility methods for working with Cursors. */
public final class CursorUtils {

    /**
     * Maximum number of parameters allowed in a Content Provider query batch to avoid SQLite
     * limits.
     */
    private static final int CONTENT_PROVIDER_MAX_BATCH_SIZE = 900;

    private CursorUtils() {}


    /**
     * Partitions a primitive {@link LongArray} into chunks of default size
     * (CONTENT_PROVIDER_MAX_BATCH_SIZE), avoiding boxed {@link Long} allocations.
     */
    @NonNull
    public static List<LongArray> partition(@NonNull LongArray array) {
        int capacity =
                (array.size() + CONTENT_PROVIDER_MAX_BATCH_SIZE - 1)
                        / CONTENT_PROVIDER_MAX_BATCH_SIZE;
        List<LongArray> parts = new ArrayList<>(capacity);
        for (int i = 0; i < array.size(); i += CONTENT_PROVIDER_MAX_BATCH_SIZE) {
            int end = Math.min(i + CONTENT_PROVIDER_MAX_BATCH_SIZE, array.size());
            LongArray chunk = new LongArray(end - i);
            for (int j = i; j < end; j++) {
                chunk.add(array.get(j));
            }
            parts.add(chunk);
        }
        return parts;
    }
}
