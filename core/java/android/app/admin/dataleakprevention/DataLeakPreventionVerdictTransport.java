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
import android.annotation.Nullable;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.util.Objects;

/** Parcelable wrapper for transporting {@link DataLeakPreventionVerdict} instances over IPC. */
@Hide
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class DataLeakPreventionVerdictTransport implements Parcelable {

    private final @NonNull DataLeakPreventionVerdict mVerdict;

    /**
     * Constructor for {@link DataLeakPreventionVerdictTransport} from a {@link
     * DataLeakPreventionVerdict}.
     *
     * @param verdict the {@link DataLeakPreventionVerdict} to wrap.
     */
    @Hide
    public DataLeakPreventionVerdictTransport(@NonNull DataLeakPreventionVerdict verdict) {
        Objects.requireNonNull(verdict);
        if (!(verdict instanceof DataLeakPreventionVerdictAllow)
                && !(verdict instanceof DataLeakPreventionVerdictBlock)
                && !(verdict instanceof DataLeakPreventionVerdictRedact)) {
            throw new IllegalArgumentException(
                    "Unexpected DataLeakPreventionVerdict type: " + verdict.getClass());
        }
        mVerdict = verdict;
    }

    private DataLeakPreventionVerdictTransport(Parcel in) {
        mVerdict =
                Objects.requireNonNull(
                        in.readParcelable(
                                DataLeakPreventionVerdictTransport.class.getClassLoader(),
                                DataLeakPreventionVerdict.class));
    }

    /** Returns the contained {@link DataLeakPreventionVerdict}. */
    @NonNull
    public DataLeakPreventionVerdict getVerdict() {
        return mVerdict;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeParcelable((Parcelable) mVerdict, flags);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DataLeakPreventionVerdictTransport that = (DataLeakPreventionVerdictTransport) o;
        return Objects.equals(mVerdict, that.mVerdict);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mVerdict);
    }

    @Override
    public String toString() {
        return "DataLeakPreventionVerdictTransport{mVerdict=" + mVerdict + "}";
    }

    /** Creator for building {@link DataLeakPreventionVerdictTransport} instances from parcels. */
    public static final @NonNull Creator<DataLeakPreventionVerdictTransport> CREATOR =
            new Creator<DataLeakPreventionVerdictTransport>() {
                @Override
                public DataLeakPreventionVerdictTransport createFromParcel(Parcel in) {
                    return new DataLeakPreventionVerdictTransport(in);
                }

                @Override
                public DataLeakPreventionVerdictTransport[] newArray(int size) {
                    return new DataLeakPreventionVerdictTransport[size];
                }
            };
}
