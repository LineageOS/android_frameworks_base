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

import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.admin.PolicyValue;
import android.os.Parcel;
import android.os.Parcelable;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.util.Objects;

/**
 * Policy value representing Data Leak Prevention Rules.
 */
@Hide
@RavenwoodKeepWholeClass
public final class DataLeakPreventionRulesPolicyValue extends PolicyValue<DataLeakPreventionRules> {

    public DataLeakPreventionRulesPolicyValue(@NonNull DataLeakPreventionRules value) {
        super(value);
    }

    private DataLeakPreventionRulesPolicyValue(Parcel in) {
        super(in.readTypedObject(DataLeakPreventionRules.CREATOR));
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        DataLeakPreventionRulesPolicyValue other = (DataLeakPreventionRulesPolicyValue) o;
        return Objects.equals(getValue(), other.getValue());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getValue());
    }

    @Override
    public String toString() {
        return "DataLeakPreventionRulesPolicyValue {mValue=" + getValue() + "}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(getValue(), flags);
    }

    @NonNull
    public static final Parcelable.Creator<DataLeakPreventionRulesPolicyValue> CREATOR =
            new Parcelable.Creator<DataLeakPreventionRulesPolicyValue>() {
                @Override
                public DataLeakPreventionRulesPolicyValue createFromParcel(Parcel in) {
                    return new DataLeakPreventionRulesPolicyValue(in);
                }

                @Override
                public DataLeakPreventionRulesPolicyValue[] newArray(int size) {
                    return new DataLeakPreventionRulesPolicyValue[size];
                }
            };
}
