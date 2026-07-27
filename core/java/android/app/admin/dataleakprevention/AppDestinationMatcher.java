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

/** Defines destination app and user affiliated states criteria for DLP. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class AppDestinationMatcher implements DestinationMatcher, Parcelable {
    // LINT.IfChange

    private final @NonNull int[] mUserAffiliatedStates;
    private final AppMatcher mAppMatcher;

    /**
     * Creates a {@link AppDestinationMatcher}.
     *
     * @param userAffiliatedStates the array of user affiliated states to match, or empty array if
     *     any user affiliated state is allowed.
     * @param appMatcher the app matcher for the destination application.
     */
    public AppDestinationMatcher(
            @NonNull @DestinationMatcher.UserAffiliatedState int[] userAffiliatedStates,
            @NonNull AppMatcher appMatcher) {
        mUserAffiliatedStates = Objects.requireNonNull(userAffiliatedStates).clone();
        for (int userAffiliatedState : mUserAffiliatedStates) {
            checkUserAffiliatedState(userAffiliatedState);
        }
        mAppMatcher = Objects.requireNonNull(appMatcher);
    }

    private AppDestinationMatcher(Parcel in) {
        mUserAffiliatedStates = Objects.requireNonNull(in.createIntArray());
        for (int userAffiliatedState : mUserAffiliatedStates) {
            checkUserAffiliatedState(userAffiliatedState);
        }
        mAppMatcher = in.readTypedObject(AppMatcher.CREATOR);
        Objects.requireNonNull(mAppMatcher);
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
     * Returns the array of user affiliated states to match, or empty list if any user
     * affiliated state is allowed.
     *
     * @return the array of user affiliated states to match, or empty list if any user
     *     affiliated state is allowed.
     */
    @NonNull
    public @DestinationMatcher.UserAffiliatedState int[] getUserAffiliatedStates() {
        return mUserAffiliatedStates.clone();
    }

    /**
     * Returns the app matcher for the destination application.
     *
     * @return the app matcher for the destination application.
     */
    @NonNull
    public AppMatcher getAppMatcher() {
        return mAppMatcher;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        AppDestinationMatcher that = (AppDestinationMatcher) o;
        return Arrays.equals(mUserAffiliatedStates, that.mUserAffiliatedStates)
                && Objects.equals(mAppMatcher, that.mAppMatcher);
    }

    @Override
    public int hashCode() {
        return Objects.hash(Arrays.hashCode(mUserAffiliatedStates), mAppMatcher);
    }

    @Override
    public String toString() {
        return "AppDestinationMatcher {"
                + "mUserAffiliatedStates="
                + Arrays.toString(mUserAffiliatedStates)
                + ", mAppMatcher="
                + mAppMatcher
                + "}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeIntArray(mUserAffiliatedStates);
        dest.writeTypedObject(mAppMatcher, flags);
    }

    /**
     * @see Parcelable.Creator
     */
    @NonNull
    public static final Parcelable.Creator<AppDestinationMatcher> CREATOR =
            new Parcelable.Creator<AppDestinationMatcher>() {
                @Override
                public AppDestinationMatcher createFromParcel(Parcel in) {
                    return new AppDestinationMatcher(in);
                }

                @Override
                public AppDestinationMatcher[] newArray(int size) {
                    return new AppDestinationMatcher[size];
                }
            };
    // LINT.ThenChange(//depot/googleplex-android/frameworks/base/services/devicepolicy/java/com/android/server/devicepolicy/DataLeakPreventionRulesPolicySerializer.java)
}
