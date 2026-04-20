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

package android.app.admin;

import android.annotation.Nullable;
import android.os.Parcel;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** @hide */
public class ListOfPackagePolicyValue extends PolicyValue<List<PackageIdentifier>> {
    @NonNull
    public static final Creator<ListOfPackagePolicyValue> CREATOR =
            new Creator<>() {
                @Override
                public ListOfPackagePolicyValue createFromParcel(Parcel source) {
                    return new ListOfPackagePolicyValue(source);
                }

                @Override
                public ListOfPackagePolicyValue[] newArray(int size) {
                    return new ListOfPackagePolicyValue[size];
                }
            };

    public ListOfPackagePolicyValue(List<PackageIdentifier> value) {
        super(value);
    }

    private ListOfPackagePolicyValue(Parcel source) {
        super(parcelToList(source));
    }

    private static List<PackageIdentifier> parcelToList(Parcel source) {
        List<PackageIdentifierTransport> value = new ArrayList<>();
        source.readParcelableList(
                value,
                PackageIdentifierTransport.class.getClassLoader(),
                PackageIdentifierTransport.class);
        return value.stream().map(PackageIdentifier::new).toList();
    }

    @Override
    public boolean equals(@Nullable Object o) {
        return o instanceof ListOfPackagePolicyValue other
                && Objects.equals(this.getValue(), other.getValue());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getValue());
    }

    @Override
    public String toString() {
        return "ListOfPackagePolicyValue { " + getValue() + " }";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeParcelableList(
                getValue().stream().map(PackageIdentifier::createTransport).toList(), flags);
    }
}
