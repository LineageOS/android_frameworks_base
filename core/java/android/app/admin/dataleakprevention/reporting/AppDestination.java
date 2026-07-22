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

package android.app.admin.dataleakprevention.reporting;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.NonNull;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.util.Objects;

/**
 * Represents an application that is the intended receiver of sensitive data during a transfer
 * attempt.
 */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class AppDestination implements Destination {
    private final @NonNull AppEntity mAppEntity;
    private final @UserAffiliatedState int mUserAffiliatedState;

    /**
     * Creates a new app destination.
     *
     * @param appEntity App entity.
     * @param userAffiliatedState User affiliated state.
     */
    @Hide
    public AppDestination(
            @NonNull AppEntity appEntity, @UserAffiliatedState int userAffiliatedState) {
        mAppEntity = Objects.requireNonNull(appEntity);
        mUserAffiliatedState = userAffiliatedState;
    }

    /** Returns the package identity of the target application. */
    public @NonNull AppEntity getAppEntity() {
        return mAppEntity;
    }

    @Override
    public @UserAffiliatedState int getUserAffiliatedState() {
        return mUserAffiliatedState;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        AppDestination that = (AppDestination) o;
        return mUserAffiliatedState == that.mUserAffiliatedState
                && Objects.equals(mAppEntity, that.mAppEntity);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mAppEntity, mUserAffiliatedState);
    }

    @Override
    public String toString() {
        return "AppDestination { appEntity = "
                + mAppEntity
                + ", userAffiliatedState = "
                + mUserAffiliatedState
                + " }";
    }
}
