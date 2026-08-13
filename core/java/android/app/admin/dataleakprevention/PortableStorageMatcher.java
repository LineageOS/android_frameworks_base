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

package android.app.admin.dataleakprevention;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

/** Matcher for portable storage (e.g. USB flash drives) destinations for Data Leak Prevention. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class PortableStorageMatcher implements StorageMatcher, Parcelable {
    // LINT.IfChange

    /** Creates a new {@link PortableStorageMatcher}. */
    public PortableStorageMatcher() {}

    private PortableStorageMatcher(Parcel in) {}

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        return true;
    }

    @Override
    public int hashCode() {
        return 0;
    }

    @Override
    public String toString() {
        return "PortableStorageMatcher {}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {}

    /** Creator for building {@link PortableStorageMatcher} instances from parcels. */
    @NonNull
    public static final Parcelable.Creator<PortableStorageMatcher> CREATOR =
            new Parcelable.Creator<PortableStorageMatcher>() {
                @Override
                public PortableStorageMatcher createFromParcel(Parcel in) {
                    return new PortableStorageMatcher(in);
                }

                @Override
                public PortableStorageMatcher[] newArray(int size) {
                    return new PortableStorageMatcher[size];
                }
            };
    // LINT.ThenChange(/frameworks/base/services/devicepolicy/java/com/android/server/devicepolicy/DataLeakPreventionRulesPolicySerializer.java)
}
