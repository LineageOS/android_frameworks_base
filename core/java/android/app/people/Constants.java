/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app.people;

import android.annotation.FlaggedApi;
import android.annotation.SystemApi;
import android.app.people.flags.Flags;

/**
 * Defines identifiers of static constants for {@link PeopleInferenceConfig}, e.g. common math
 * constants. They are mainly used as keys in {@link Operand}. All ID values are negative to
 * distinguish from {@link FeatureId}s.
 */
@SystemApi
@FlaggedApi(Flags.FLAG_ENABLE_PWM_SERVICE)
public final class Constants {
    private Constants() {}

    /** The ID of the mathematical constant e. */
    public static final int KEY_E = -1;

    /** The ID for referring to the current score of the {@link Entity} being evaluated. */
    public static final int KEY_CURRENT_SCORE = -2;

    /** The ID for referring to the current time in milliseconds. */
    public static final int KEY_CURRENT_TIME_MILLIS = -3;
}
