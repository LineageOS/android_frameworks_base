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
import android.annotation.IntDef;
import android.annotation.SuppressLint;
import android.ravenwood.annotation.RavenwoodKeepWholeClass;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * Represents a generic endpoint or container that receives data during a transfer event.
 *
 * <p>Note: additional implementations of this interface may be added in future SDKs. Developers
 * should not assume a fixed set of implementations.
 */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
@RavenwoodKeepWholeClass
public interface Destination {

    @Retention(RetentionPolicy.SOURCE)
    @SuppressLint("PublicTypedef")
    @IntDef({
        USER_AFFILIATED_STATE_UNSPECIFIED,
        USER_AFFILIATED_STATE_SELF,
        USER_AFFILIATED_STATE_AFFILIATED,
        USER_AFFILIATED_STATE_OTHER
    })
    @Hide
    @interface UserAffiliatedState {}

    /** The state of the destination user's affiliation is unspecified. */
    int USER_AFFILIATED_STATE_UNSPECIFIED = 0;

    /** The destination is within the same profile / user. */
    int USER_AFFILIATED_STATE_SELF = 1;

    /** The destination is an affiliated profile / user. */
    int USER_AFFILIATED_STATE_AFFILIATED = 2;

    /** The destination is an unaffiliated profile / user. */
    int USER_AFFILIATED_STATE_OTHER = 3;

    /**
     * Returns the authorization relationship between the current profile and the user profile
     * owning this destination.
     */
    @UserAffiliatedState
    int getUserAffiliatedState();
}
