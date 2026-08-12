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

package com.android.internal.os;

import android.annotation.NonNull;
import android.os.Parcel;

/**
 * Reads eBPF map contents directly in native code using BPF_MAP_LOOKUP_BATCH.
 */
public class BpfMapReader {
    public static final int KEY_TYPE_INT32 = 0;
    public static final int KEY_TYPE_INT64 = 1;
    public static final int KEY_TYPE_STRING = 2;
    public static final int KEY_TYPE_NO_KEY = 3;

    private static native boolean nativePullBpfMap(String path, Parcel parcel);

    /**
     * Reads all entries from the specified eBPF map into the provided Parcel.
     *
     * @param path Path to the pinned eBPF map in /sys/fs/bpf
     * @param parcel Destination Parcel object
     * @return true if successfully read, false otherwise
     */
    public static boolean pullBpfMap(@NonNull String path, @NonNull Parcel parcel) {
        return nativePullBpfMap(path, parcel);
    }
}
