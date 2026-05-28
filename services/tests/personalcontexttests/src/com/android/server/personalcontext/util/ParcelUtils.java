/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.server.personalcontext.util;

import static com.google.common.truth.Truth.assertThat;

import android.os.Parcel;
import android.os.Parcelable;

/** Utility class for test helper functions that handle Parcels and Parcelables. */
public class ParcelUtils {
    /** takes a Parcellable, parcels it, unparcels it, and returns the unparceled version. */
    public static <T extends Parcelable> T roundTripThroughParcel(T original) {
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeParcelable(original, 0);
            final int dataSize = parcel.dataPosition();

            // Reset data position for read.
            parcel.setDataPosition(0);
            final T fromParcel = (T) parcel.readParcelable(null, original.getClass());

            // Same size of data is written and read.
            assertThat(dataSize).isEqualTo(parcel.dataPosition());
            return (T) fromParcel;
        } finally {
            parcel.recycle();
        }
    }
}
