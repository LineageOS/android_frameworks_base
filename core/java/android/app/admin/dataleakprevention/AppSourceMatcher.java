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

/** Defines source app criteria for DLP. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class AppSourceMatcher implements SourceMatcher, Parcelable {
    // LINT.IfChange

    private final AppMatcher mAppMatcher;

    /**
     * Creates a {@link AppSourceMatcher}.
     *
     * @param appMatcher the app matcher for the source application.
     */
    public AppSourceMatcher(@NonNull AppMatcher appMatcher) {
        mAppMatcher = Objects.requireNonNull(appMatcher);
    }

    private AppSourceMatcher(Parcel in) {
        mAppMatcher = in.readTypedObject(AppMatcher.CREATOR);
        Objects.requireNonNull(mAppMatcher);
    }

    /**
     * Returns the app matcher for the source application.
     *
     * @return the app matcher
     */
    @NonNull
    public AppMatcher getAppMatcher() {
        return mAppMatcher;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        AppSourceMatcher that = (AppSourceMatcher) o;
        return Objects.equals(mAppMatcher, that.mAppMatcher);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mAppMatcher);
    }

    @Override
    public String toString() {
        return "AppSourceMatcher {mAppMatcher=" + mAppMatcher + "}";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) {
        dest.writeTypedObject(mAppMatcher, flags);
    }

    /**
     * @see Parcelable.Creator
     */
    @NonNull
    public static final Parcelable.Creator<AppSourceMatcher> CREATOR =
            new Parcelable.Creator<AppSourceMatcher>() {
                @Override
                public AppSourceMatcher createFromParcel(Parcel in) {
                    return new AppSourceMatcher(in);
                }

                @Override
                public AppSourceMatcher[] newArray(int size) {
                    return new AppSourceMatcher[size];
                }
            };
    // LINT.ThenChange(//depot/googleplex-android/frameworks/base/services/devicepolicy/java/com/android/server/devicepolicy/DataLeakPreventionRulesPolicySerializer.java)
}
