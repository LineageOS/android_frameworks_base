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
 * Represents the state of a precondition, containing its definition schema
 * and zero or more evaluated instances.
 */
data class PreconditionState(
    /**
     * The schema definition of the precondition.
     */
    val definition: PreconditionDefinition,

    /**
     * The set of evaluated instances for this precondition, or null if not yet evaluated.
     */
    val instances: Set<PreconditionInstance>? = null
) 
