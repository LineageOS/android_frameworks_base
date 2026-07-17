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
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Represents a 'redact' verdict for a Data Leak Prevention (DLP) check.
 *
 * <p>Note: This verdict is only supported for screen leak prevention.
 */
@Hide
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class DataLeakPreventionVerdictRedact
        implements DataLeakPreventionVerdict, Parcelable {

    private final @NonNull int[] mRedactAppUids;

    /**
     * Constructor for {@link DataLeakPreventionVerdictRedact} from an array of application UIDs.
     *
     * @param redactAppUids the array of application UIDs whose screen content needs to be redacted.
     */
    public DataLeakPreventionVerdictRedact(@NonNull int[] redactAppUids) {
        mRedactAppUids = Objects.requireNonNull(redactAppUids);
    }

    /**
     * Constructor for {@link DataLeakPreventionVerdictRedact} from a list of application UIDs.
     *
     * @param redactAppUids the list of application UIDs whose screen content needs to be redacted.
     */
    public DataLeakPreventionVerdictRedact(@NonNull List<Integer> redactAppUids) {
        Objects.requireNonNull(redactAppUids);
        mRedactAppUids = new int[redactAppUids.size()];
        for (int i = 0; i < redactAppUids.size(); i++) {
            mRedactAppUids[i] = redactAppUids.get(i);
        }
    }

    private DataLeakPreventionVerdictRedact(Parcel in) {
        mRedactAppUids = Objects.requireNonNull(in.createIntArray());
    }

    /** Returns the list of application UIDs whose screen content needs to be redacted. */
    @NonNull
    public int[] getRedactAppUids() {
        return mRedactAppUids;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeIntArray(mRedactAppUids);
    }

    @Override
    public String toString() {
        return "DataLeakPreventionVerdictRedact{redactAppUids="
                + Arrays.toString(mRedactAppUids)
                + "}";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DataLeakPreventionVerdictRedact that = (DataLeakPreventionVerdictRedact) o;
        return Arrays.equals(mRedactAppUids, that.mRedactAppUids);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(mRedactAppUids);
    }

    /** Creator for building {@link DataLeakPreventionVerdictRedact} instances from parcels. */
    public static final @NonNull Creator<DataLeakPreventionVerdictRedact> CREATOR =
            new Creator<DataLeakPreventionVerdictRedact>() {
                @Override
                public DataLeakPreventionVerdictRedact createFromParcel(Parcel in) {
                    return new DataLeakPreventionVerdictRedact(in);
                }

                @Override
                public DataLeakPreventionVerdictRedact[] newArray(int size) {
                    return new DataLeakPreventionVerdictRedact[size];
                }
            };
}
