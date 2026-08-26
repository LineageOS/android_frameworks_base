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

package android.processor.devicepolicy;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/** Defines validation rules for integer policies and integer fields inside complex policies. */
@Retention(RetentionPolicy.CLASS)
public @interface IntegerValidation {
    /** The minimum value this integer policy can take, inclusive. */
    int minValue() default Integer.MIN_VALUE;

    /** The maximum value this integer policy can take, inclusive. */
    int maxValue() default Integer.MAX_VALUE;
}
