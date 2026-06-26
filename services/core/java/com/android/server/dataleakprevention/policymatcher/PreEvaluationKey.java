/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.dataleakprevention.policymatcher;

import android.annotation.NonNull;

import java.util.Objects;

/** Key for caching pre-evaluation results for a given source package and action type. */
public final class PreEvaluationKey {
    private final @NonNull String mSourcePkg;
    private final int mActionType;

    public PreEvaluationKey(@NonNull String sourcePkg, int actionType) {
        mSourcePkg = sourcePkg;
        mActionType = actionType;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof PreEvaluationKey)) {
            return false;
        }
        PreEvaluationKey that = (PreEvaluationKey) o;
        return mActionType == that.mActionType
                && Objects.equals(mSourcePkg, that.mSourcePkg);
    }

    @Override
    public int hashCode() {
        return Objects.hash(mSourcePkg, mActionType);
    }
}
