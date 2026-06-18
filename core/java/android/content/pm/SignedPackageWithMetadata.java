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

package android.content.pm;

import static android.permission.flags.Flags.FLAG_ALLOWLIST_V2_CHANGES_ENABLED;

import android.annotation.FlaggedApi;
import android.annotation.NonNull;
import android.annotation.SystemApi;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Objects;

/**
 * A data class representing a {@link SignedPackage} and its associated metadata.
 */
@SystemApi
@FlaggedApi(FLAG_ALLOWLIST_V2_CHANGES_ENABLED)
public final class SignedPackageWithMetadata implements Parcelable {

    @NonNull
    private final SignedPackage mSignedPackage;
    @NonNull
    private final Bundle mMetadata;

    /**
     * Create a new instance of SignedPackageWithMetadata
     * @param signedPackage The signed package
     * @param metadata The metadata associated with the package
     */
    public SignedPackageWithMetadata(
            @NonNull SignedPackage signedPackage, @NonNull Bundle metadata) {
        mSignedPackage = Objects.requireNonNull(signedPackage, "signedPackage cannot be null");
        mMetadata = Objects.requireNonNull(metadata, "metadata cannot be null");
    }

    private SignedPackageWithMetadata(@NonNull Parcel in) {
        mSignedPackage = Objects.requireNonNull(
                in.readParcelable(SignedPackage.class.getClassLoader(), SignedPackage.class));
        mMetadata = Objects.requireNonNull(in.readBundle(getClass().getClassLoader()));
    }

    public static final @NonNull Creator<SignedPackageWithMetadata> CREATOR = new Creator<>() {
        @Override
        public SignedPackageWithMetadata createFromParcel(Parcel in) {
            return new SignedPackageWithMetadata(in);
        }

        @Override
        public SignedPackageWithMetadata[] newArray(int size) {
            return new SignedPackageWithMetadata[size];
        }
    };

    /**
     * Returns the signed package.
     */
    @NonNull
    public SignedPackage getSignedPackage() {
        return mSignedPackage;
    }

    /**
     * Returns the metadata associated with the package.
     */
    @NonNull
    public Bundle getMetadata() {
        return mMetadata;
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeParcelable(mSignedPackage, flags);
        dest.writeBundle(mMetadata);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SignedPackageWithMetadata that)) return false;
        if (!mSignedPackage.equals(that.mSignedPackage)) return false;
        return bundleEquals(mMetadata, that.mMetadata);
    }

    private static boolean bundleEquals(Bundle a, Bundle b) {
        if (a == b) return true;
        if (a.size() != b.size()) return false;
        for (String key : a.keySet()) {
            Object valueA = a.get(key);
            Object valueB = b.get(key);
            if (valueA instanceof Bundle && valueB instanceof Bundle) {
                if (!bundleEquals((Bundle) valueA, (Bundle) valueB)) return false;
            } else if (!Objects.deepEquals(valueA, valueB)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public int hashCode() {
        // Hash collision risk accepted to avoid expensive deep Bundle hashing
        return Objects.hash(mSignedPackage, mMetadata.size());
    }

    @Override
    public String toString() {
        return "SignedPackageWithMetadata{"
                + "signedPackage=" + mSignedPackage
                + ", metadata=" + mMetadata
                + "}";
    }
}
