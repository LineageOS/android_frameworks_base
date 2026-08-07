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
package com.android.settingslib.graph

/**
 * Represents a concrete instance of a precondition check, including the parameters
 * used, whether it is met (allowed), the reason if it is not met, and its stability level.
 */
data class PreconditionInstance(
    /**
     * Map of parameter values used for this precondition instance.
     */
    val parametersMap: ParametersMap?,

    /**
     * Whether the precondition is met (allowed) or not.
     */
    val allowed: Boolean,

    /**
     * The reason why the precondition is not allowed, if applicable.
     */
    val disallowedReason: String? = null,

    /**
     * The stability level of this precondition instance.
     */
    val stabilityLevel: Int
) 
