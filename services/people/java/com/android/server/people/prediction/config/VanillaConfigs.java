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

package com.android.server.people.prediction.config;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.people.RankingSpec;

/**
 * Predefined vanilla ranking specifications for PeopleService prediction.
 */
public final class VanillaConfigs {

    @NonNull
    public static final String PREDEFINED_VANILLA = "vanilla";

    // TODO(b/503383797): fill in vanilla config
    @NonNull
    public static final RankingSpec VANILLA_RANKING_SPEC = new RankingSpec.Builder().build();

    /**
     * Returns the predefined {@link RankingSpec} for the given predefinedSpecName,
     * or {@code null} if unrecognized.
     */
    @Nullable
    public static RankingSpec getPredefinedRankingSpec(@Nullable String predefinedSpecName) {
        if (PREDEFINED_VANILLA.equals(predefinedSpecName)) {
            return VANILLA_RANKING_SPEC;
        }
        return null;
    }

    private VanillaConfigs() {
    }
}
