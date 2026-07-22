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

/** Represents a virtual or physical storage medium receiving data during a file transfer. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class StorageDestination implements Destination {
    private final @NonNull StorageEntity mStorageEntity;
    private final @UserAffiliatedState int mUserAffiliatedState;

    /**
     * Creates a new storage destination.
     *
     * @param storageEntity Storage entity.
     * @param userAffiliatedState User affiliated state.
     */
    @Hide
    public StorageDestination(
            @NonNull StorageEntity storageEntity, @UserAffiliatedState int userAffiliatedState) {
        mStorageEntity = Objects.requireNonNull(storageEntity);
        mUserAffiliatedState = userAffiliatedState;
    }

    /** Returns the hardware or system identity tracking the volume targeted by this operation. */
    public @NonNull StorageEntity getStorageEntity() {
        return mStorageEntity;
    }

    @Override
    public @UserAffiliatedState int getUserAffiliatedState() {
        return mUserAffiliatedState;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        StorageDestination that = (StorageDestination) o;
        return mUserAffiliatedState == that.mUserAffiliatedState
                && Objects.equals(mStorageEntity, that.mStorageEntity);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mStorageEntity, mUserAffiliatedState);
    }

    @Override
    public String toString() {
        return "StorageDestination { storageEntity = "
                + mStorageEntity
                + ", userAffiliatedState = "
                + mUserAffiliatedState
                + " }";
    }
}
