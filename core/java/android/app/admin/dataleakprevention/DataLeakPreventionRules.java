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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Data Leak Prevention (DLP) rules. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class DataLeakPreventionRules implements Parcelable {
    // LINT.IfChange

    private final List<DataLeakPreventionRule> mRules;

    /**
     * Creates a {@link DataLeakPreventionRules} with the given rules.
     *
     * The order of the rules in the list is significant. When evaluating an event against the
     * policy, the rules are evaluated sequentially in the order they are provided, and the first
     * matching rule is applied. If the rules is an empty list, it means no Data Leak Prevention
     * rules will be applied and existing rules will be removed.
     *
     * @param rules the list of rules, ordered by evaluation priority.
     */
    public DataLeakPreventionRules(@NonNull List<DataLeakPreventionRule> rules) {
        mRules = new ArrayList<>(Objects.requireNonNull(rules));
    }

    private DataLeakPreventionRules(Parcel in) {
        mRules = new ArrayList<>();
        byte[] bytes = in.readBlob();
        if (bytes == null) {
            throw new android.os.BadParcelableException("byte array is null");
        }
        Parcel data = Parcel.obtain();
        try {
            data.unmarshall(bytes, 0, bytes.length);
            data.setDataPosition(0);
            data.readTypedList(mRules, DataLeakPreventionRule.CREATOR);
            data.enforceNoDataAvail();
        } finally {
            data.recycle();
        }
    }

    /**
     * Returns the list of rules.
     *
     * @return the list of rules
     */
    @NonNull
    public List<DataLeakPreventionRule> getRules() {
        return Collections.unmodifiableList(mRules);
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DataLeakPreventionRules other = (DataLeakPreventionRules) o;
        return Objects.equals(mRules, other.mRules);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mRules);
    }

    @Override
    public String toString() {
        return "DataLeakPreventionRules {mRules=" + mRules + "}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        Parcel data = Parcel.obtain();
        try {
            data.writeTypedList(mRules);
            dest.writeBlob(data.marshall());
        } finally {
            data.recycle();
        }
    }

    /**
     * @see Parcelable.Creator
     */
    @NonNull
    public static final Parcelable.Creator<DataLeakPreventionRules> CREATOR =
            new Parcelable.Creator<DataLeakPreventionRules>() {
                @Override
                public DataLeakPreventionRules createFromParcel(Parcel in) {
                    return new DataLeakPreventionRules(in);
                }

                @Override
                public DataLeakPreventionRules[] newArray(int size) {
                    return new DataLeakPreventionRules[size];
                }
            };
    // LINT.ThenChange(//depot/googleplex-android/frameworks/base/services/devicepolicy/java/com/android/server/devicepolicy/DataLeakPreventionRulesPolicySerializer.java)
}
