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

package android.os.allowlist;

import static android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.content.pm.SignedPackageWithMetadata;
import android.os.BadParcelableException;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.ArrayMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A Parcelable that is a map of {@link SignedPackageWithMetadata} to a list of
 * {@link SignedPackageWithMetadata} in allowlist.
 */
@SystemApi
@FlaggedApi(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
public final class SignedPackageWithMetadataMultiMap implements Parcelable {
    private final Map<SignedPackageWithMetadata, List<SignedPackageWithMetadata>> mMap;

    /**
     * Constructor of SignedPackageWithMetadataMultiMap
     * @param map A map of SignedPackageWithMetadata to a list of SignedPackageWithMetadata
     */
    public SignedPackageWithMetadataMultiMap(
            @NonNull Map<SignedPackageWithMetadata, List<SignedPackageWithMetadata>> map) {
        mMap = map;
    }

    private SignedPackageWithMetadataMultiMap(Parcel in) {
        int size = in.readInt();
        if (size < 0) {
            throw new BadParcelableException("Invalid map size: " + size);
        }
        mMap = new ArrayMap<>();
        for (int i = 0; i < size; i++) {
            SignedPackageWithMetadata key = in.readParcelable(
                    SignedPackageWithMetadata.class.getClassLoader(),
                    SignedPackageWithMetadata.class);
            ArrayList<SignedPackageWithMetadata> value = new ArrayList<>();
            in.readTypedList(value, SignedPackageWithMetadata.CREATOR);
            mMap.put(key, value);
        }
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeInt(mMap.size());
        for (Map.Entry<SignedPackageWithMetadata, List<SignedPackageWithMetadata>> entry :
                mMap.entrySet()) {
            dest.writeParcelable(entry.getKey(), flags);
            dest.writeTypedList(entry.getValue());
        }
    }

    /**
     * Get the SignedPackageWithMetadata map
     * @return A map of SignedPackageWithMetadata to a list of SignedPackageWithMetadata
     */
    @NonNull
    public Map<SignedPackageWithMetadata, List<SignedPackageWithMetadata>> getMap() {
        return mMap;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        SignedPackageWithMetadataMultiMap that = (SignedPackageWithMetadataMultiMap) o;
        return Objects.equals(mMap, that.mMap);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(mMap);
    }

    public static final @NonNull Creator<SignedPackageWithMetadataMultiMap> CREATOR =
            new Creator<>() {
                @Override
                public SignedPackageWithMetadataMultiMap createFromParcel(Parcel in) {
                    return new SignedPackageWithMetadataMultiMap(in);
                }

                @Override
                public SignedPackageWithMetadataMultiMap[] newArray(int size) {
                    return new SignedPackageWithMetadataMultiMap[size];
                }
            };
}
