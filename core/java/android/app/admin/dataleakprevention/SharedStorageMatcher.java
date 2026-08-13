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

import java.util.Arrays;
import java.util.Objects;

/** Matcher for shared storage (e.g. Download directory) destinations for Data Leak Prevention. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class SharedStorageMatcher implements StorageMatcher, Parcelable {
    // LINT.IfChange

    private final @NonNull int[] mUserAffiliatedStates;

    /**
     * Creates a {@link SharedStorageMatcher}.
     *
     * @param userAffiliatedStates the array of user affiliated states to match, or empty array if
     *     any user affiliated state is allowed.
     */
    public SharedStorageMatcher(
            @NonNull @DestinationMatcher.UserAffiliatedState int[] userAffiliatedStates) {
        mUserAffiliatedStates = Objects.requireNonNull(userAffiliatedStates).clone();
        for (int userAffiliatedState : mUserAffiliatedStates) {
            checkUserAffiliatedState(userAffiliatedState);
        }
    }

    private SharedStorageMatcher(Parcel in) {
        mUserAffiliatedStates = Objects.requireNonNull(in.createIntArray());
        for (int userAffiliatedState : mUserAffiliatedStates) {
            checkUserAffiliatedState(userAffiliatedState);
        }
    }

    private void checkUserAffiliatedState(
            @DestinationMatcher.UserAffiliatedState int userAffiliatedState) {
        if (userAffiliatedState != DestinationMatcher.USER_AFFILIATED_STATE_SELF
                && userAffiliatedState != DestinationMatcher.USER_AFFILIATED_STATE_AFFILIATED
                && userAffiliatedState != DestinationMatcher.USER_AFFILIATED_STATE_OTHER) {
            throw new IllegalArgumentException(
                    "Invalid destination user affiliated state: " + userAffiliatedState);
        }
    }

    /**
     * Returns the array of user affiliated states to match, or empty array if any user affiliated
     * state is allowed.
     *
     * @return the array of user affiliated states to match, or empty array if any user affiliated
     *     state is allowed.
     */
    @NonNull
    public @DestinationMatcher.UserAffiliatedState int[] getUserAffiliatedStates() {
        return mUserAffiliatedStates.clone();
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        SharedStorageMatcher that = (SharedStorageMatcher) o;
        return Arrays.equals(mUserAffiliatedStates, that.mUserAffiliatedStates);
    }

    @Override
    public int hashCode() {
        return Objects.hash(Arrays.hashCode(mUserAffiliatedStates));
    }

    @Override
    public String toString() {
        return "SharedStorageMatcher {"
                + "mUserAffiliatedStates="
                + Arrays.toString(mUserAffiliatedStates)
                + "}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeIntArray(mUserAffiliatedStates);
    }

    /** Creator for building {@link SharedStorageMatcher} instances from parcels. */
    @NonNull
    public static final Parcelable.Creator<SharedStorageMatcher> CREATOR =
            new Parcelable.Creator<SharedStorageMatcher>() {
                @Override
                public SharedStorageMatcher createFromParcel(Parcel in) {
                    return new SharedStorageMatcher(in);
                }

                @Override
                public SharedStorageMatcher[] newArray(int size) {
                    return new SharedStorageMatcher[size];
                }
            };
    // LINT.ThenChange(/frameworks/base/services/devicepolicy/java/com/android/server/devicepolicy/DataLeakPreventionRulesPolicySerializer.java)
}
