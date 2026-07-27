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
import android.annotation.Hide;
import android.annotation.IntDef;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Base interface for defining destination criteria for Data Leak Prevention. */
@FlaggedApi(android.app.dataleakprevention.flags.Flags.FLAG_ENABLE_DATA_LEAK_PREVENTION)
public interface DestinationMatcher {
    @Hide
    @Retention(RetentionPolicy.SOURCE)
    @IntDef({
        USER_AFFILIATED_STATE_SELF,
        USER_AFFILIATED_STATE_AFFILIATED,
        USER_AFFILIATED_STATE_OTHER,
    })
    public @interface UserAffiliatedState {}

    /** Indicates the source and destination users are the same. */
    public static final int USER_AFFILIATED_STATE_SELF = 1;

    /** Indicates the source and destination users are affiliated. */
    public static final int USER_AFFILIATED_STATE_AFFILIATED = 2;

    /** Indicates the source and destination users are different and also not affiliated. */
    public static final int USER_AFFILIATED_STATE_OTHER = 3;
}
