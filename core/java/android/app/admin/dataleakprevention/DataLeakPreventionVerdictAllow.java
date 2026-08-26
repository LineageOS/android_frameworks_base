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
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

/** Represents an 'allow' verdict for a Data Leak Prevention (DLP) check. */
@SystemApi
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class DataLeakPreventionVerdictAllow implements DataLeakPreventionVerdict, Parcelable {

    @Hide
    public DataLeakPreventionVerdictAllow() {}

    private DataLeakPreventionVerdictAllow(Parcel in) {}

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {}

    @Override
    public String toString() {
        return "DataLeakPreventionVerdictAllow{}";
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o != null && getClass() == o.getClass());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }

    /** Creator for building {@link DataLeakPreventionVerdictAllow} instances from parcels. */
    public static final @NonNull Creator<DataLeakPreventionVerdictAllow> CREATOR =
            new Creator<DataLeakPreventionVerdictAllow>() {
                @Override
                public DataLeakPreventionVerdictAllow createFromParcel(Parcel in) {
                    return new DataLeakPreventionVerdictAllow(in);
                }

                @Override
                public DataLeakPreventionVerdictAllow[] newArray(int size) {
                    return new DataLeakPreventionVerdictAllow[size];
                }
            };
}
