/*
 * Copyright (C) 2024 The Android Open Source Project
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

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SystemApi;
import android.app.appfunctions.flags.Flags;
import android.os.Parcel;
import android.os.Parcelable;

import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;

/**
 * A data class representing a package and an optional SHA-256 hash of its signing certificate.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_APP_FUNCTION_PERMISSION_V2)
public final class SignedPackage implements Parcelable {

    private static final String WILDCARD_PACKAGE_NAME = "*";

    private final boolean mWildcardPackageName;

    @Nullable
    private final String mPackageName;
    @Nullable
    private final byte[] mCertificateDigest;

    /**
     * Create a new instance of SignedPackage.
     *
     * @param packageName The name of the package. Starting in {@link
     *                    android.os.Build.VERSION_CODES_FULL#CINNAMON_BUN}, this constructor
     *                    can take a {@code *} value which indicates this instance represents any
     *                    package. This will mainly be used with filtering logic and represents that
     *                    all packages will match a certain filter criteria.
     * @param certificateDigest The sha-256 hash of the package's signing certificate, or null if
     *                          none
     */
    public SignedPackage(@NonNull String packageName, @Nullable byte[] certificateDigest) {
        mWildcardPackageName = WILDCARD_PACKAGE_NAME.equals(packageName);
        // TODO(b/516888899): validate package name
        mPackageName = mWildcardPackageName ? null : packageName;
        mCertificateDigest = certificateDigest;
    }

    @Hide
    public SignedPackage(@NonNull Parcel data) {
        String packageName = Objects.requireNonNull(data.readString8());
        mWildcardPackageName = WILDCARD_PACKAGE_NAME.equals(packageName);
        mPackageName = mWildcardPackageName ? null : packageName;
        mCertificateDigest = data.createByteArray();
    }

    @Hide
    public SignedPackage(@NonNull SignedPackageParcel data) {
        mWildcardPackageName = WILDCARD_PACKAGE_NAME.equals(data.packageName);
        mPackageName = mWildcardPackageName ? null : data.packageName;
        mCertificateDigest = data.certificateDigest;
    }

    @Hide
    public SignedPackageParcel toSignedPackageParcel() {
        SignedPackageParcel parcel = new SignedPackageParcel();
        parcel.packageName = mWildcardPackageName ? WILDCARD_PACKAGE_NAME : mPackageName;
        parcel.certificateDigest = mCertificateDigest;
        return parcel;
    }


    public static final @NonNull Creator<SignedPackage> CREATOR = new Creator<>() {
        @Override
        public SignedPackage createFromParcel(Parcel in) {
            return new SignedPackage(in);
        }

        @Override
        public SignedPackage[] newArray(int size) {
            return new SignedPackage[size];
        }
    };

    /**
     * Get the package name. If this instance was constructed with a wildcard package name {@code
     * *}, the method will throw an {@link IllegalStateException}.
     */
    public @NonNull String getPackageName() {
        if (isWildcardPackageName()) {
            throw new IllegalStateException(
                    "Cannot get package name from a SignedPackage with wildcard package name");
        }
        return mPackageName;
    }

    /** @return the certificate digest. If none was provided, the method will throw an Exception */
    public @NonNull byte[] getCertificateDigest() {
        return Objects.requireNonNull(mCertificateDigest);
    }

    /** @return true if this SignedPackage has a certificate attached, false otherwise */
    public boolean hasCertificateDigest() {
        return mCertificateDigest != null;
    }

    // TODO(b/519283854): Make System API in 26Q4.
    /** @hide */
    public boolean isWildcardPackageName() {
        return mWildcardPackageName;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SignedPackage that)) return false;
        return Objects.equals(mPackageName, that.mPackageName) && Arrays.equals(
                mCertificateDigest, that.mCertificateDigest);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mPackageName, Arrays.hashCode(mCertificateDigest));
    }

    @Override
    public String toString() {
        return "SignedPackage{"
                + "packageName=" + mPackageName
                + ", certificateDigest=" + (mCertificateDigest == null ? "null"
                : HexFormat.of().formatHex(mCertificateDigest)) + "}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@androidx.annotation.NonNull Parcel dest, int flags) {
        dest.writeString8(mWildcardPackageName ? WILDCARD_PACKAGE_NAME : mPackageName);
        dest.writeByteArray(mCertificateDigest);
    }
}
