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
import android.util.ArraySet;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;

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

    private final @NonNull Set<Integer> mRedactAppUids;

    /**
     * Constructor for {@link DataLeakPreventionVerdictRedact} from a set of application UIDs.
     *
     * @param redactAppUids the set of application UIDs whose screen content needs to be redacted.
     */
    public DataLeakPreventionVerdictRedact(@NonNull Set<Integer> redactAppUids) {
        Objects.requireNonNull(redactAppUids);
        mRedactAppUids = Collections.unmodifiableSet(new ArraySet<>(redactAppUids));
    }

    /**
     * Constructor for {@link DataLeakPreventionVerdictRedact} from an array of application UIDs.
     *
     * @param redactAppUids the array of application UIDs whose screen content needs to be redacted.
     */
    public DataLeakPreventionVerdictRedact(@NonNull int[] redactAppUids) {
        Objects.requireNonNull(redactAppUids);
        ArraySet<Integer> set = new ArraySet<>(redactAppUids.length);
        for (int uid : redactAppUids) {
            set.add(uid);
        }
        mRedactAppUids = Collections.unmodifiableSet(set);
    }

    /**
     * Constructor for {@link DataLeakPreventionVerdictRedact} from a list of application UIDs.
     *
     * @param redactAppUids the list of application UIDs whose screen content needs to be redacted.
     */
    public DataLeakPreventionVerdictRedact(@NonNull List<Integer> redactAppUids) {
        Objects.requireNonNull(redactAppUids);
        mRedactAppUids = Collections.unmodifiableSet(new ArraySet<>(redactAppUids));
    }

    private DataLeakPreventionVerdictRedact(Parcel in) {
        this(Objects.requireNonNull(in.createIntArray()));
    }

    /** Returns the set of application UIDs whose screen content needs to be redacted. */
    @NonNull
    public Set<Integer> getRedactAppUids() {
        return mRedactAppUids;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        int[] array = new int[mRedactAppUids.size()];
        int i = 0;
        for (int uid : mRedactAppUids) {
            array[i++] = uid;
        }
        dest.writeIntArray(array);
    }

    @Override
    public String toString() {
        return "DataLeakPreventionVerdictRedact{redactAppUids=" + mRedactAppUids + "}";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DataLeakPreventionVerdictRedact that = (DataLeakPreventionVerdictRedact) o;
        return Objects.equals(mRedactAppUids, that.mRedactAppUids);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(mRedactAppUids);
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
