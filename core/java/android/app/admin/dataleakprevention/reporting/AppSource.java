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

import java.util.List;
import java.util.Objects;

/** Represents an originating pool of applications that sourced the sensitive data. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public final class AppSource implements Source {
    private final @NonNull List<AppEntity> mAppEntities;

    /**
     * Creates a new {@link AppSource} with the list of app entities.
     *
     * <p>The provided list must not be empty.
     *
     * @throws IllegalArgumentException if the list is empty.
     */
    @Hide
    public AppSource(@NonNull List<AppEntity> appEntities) {
        if (appEntities.isEmpty()) {
            throw new IllegalArgumentException("appEntities cannot be empty");
        }
        mAppEntities = List.copyOf(appEntities);
    }

    /** Returns the list of applications acting as the source of the data leak. */
    public @NonNull List<AppEntity> getAppEntities() {
        return mAppEntities;
    }

    @Override
    public String toString() {
        return "AppSource { appEntities = " + mAppEntities + " }";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        AppSource that = (AppSource) o;
        return Objects.equals(mAppEntities, that.mAppEntities);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mAppEntities);
    }
}
