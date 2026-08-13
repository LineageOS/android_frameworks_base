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

import java.util.Objects;

/** A type of {@link DestinationMatcher} that matches storage destinations. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class StorageDestinationMatcher implements DestinationMatcher, Parcelable {
    // LINT.IfChange

    private final StorageMatcher mStorageMatcher;

    /**
     * Creates a new {@link StorageDestinationMatcher}.
     *
     * @param storageMatcher the storage matcher for the destination storage, must be an instance of
     *     {@link SharedStorageMatcher} or {@link PortableStorageMatcher}.
     */
    public StorageDestinationMatcher(@NonNull StorageMatcher storageMatcher) {
        checkStorageMatcher(storageMatcher);
        mStorageMatcher = storageMatcher;
    }

    private StorageDestinationMatcher(Parcel in) {
        StorageMatcher storageMatcher =
                Objects.requireNonNull(
                        in.readParcelable(
                                StorageMatcher.class.getClassLoader(), StorageMatcher.class));
        checkStorageMatcher(storageMatcher);
        mStorageMatcher = storageMatcher;
    }

    /**
     * Returns the storage matcher for the destination storage.
     *
     * <p>The storage matcher is an instance of {@link SharedStorageMatcher} or {@link
     * PortableStorageMatcher}.
     *
     * @return the storage matcher for the destination storage.
     */
    @NonNull
    public StorageMatcher getStorageMatcher() {
        return mStorageMatcher;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        StorageDestinationMatcher that = (StorageDestinationMatcher) o;
        return Objects.equals(mStorageMatcher, that.mStorageMatcher);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mStorageMatcher);
    }

    @Override
    public String toString() {
        return "StorageDestinationMatcher {" + "mStorageMatcher=" + mStorageMatcher + "}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeParcelable((Parcelable) mStorageMatcher, flags);
    }

    /** Creator for building {@link StorageDestinationMatcher} instances from parcels. */
    @NonNull
    public static final Parcelable.Creator<StorageDestinationMatcher> CREATOR =
            new Parcelable.Creator<StorageDestinationMatcher>() {
                @Override
                public StorageDestinationMatcher createFromParcel(Parcel in) {
                    return new StorageDestinationMatcher(in);
                }

                @Override
                public StorageDestinationMatcher[] newArray(int size) {
                    return new StorageDestinationMatcher[size];
                }
            };

    private static void checkStorageMatcher(StorageMatcher storageMatcher) {
        if (storageMatcher == null
                || (!(storageMatcher instanceof SharedStorageMatcher)
                        && !(storageMatcher instanceof PortableStorageMatcher))) {
            throw new IllegalArgumentException(
                    "storageMatcher must be an instance of SharedStorageMatcher or"
                            + " PortableStorageMatcher");
        }
    }
    // LINT.ThenChange(/frameworks/base/services/devicepolicy/java/com/android/server/devicepolicy/DataLeakPreventionRulesPolicySerializer.java)
}
