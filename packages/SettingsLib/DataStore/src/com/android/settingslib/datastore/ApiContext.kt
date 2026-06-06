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
package com.android.settingslib.datastore

/**
 * Provides controlled, timed, and cached access to Android system services
 * within the API framework.
 *
 * This interface serves as the primary gateway for API-First screens to interact
 * with underlying Android system services. It replaces direct usage of the
 * raw Android [Context] for service access.
 *
 * Implementations of this interface are responsible for:
 * - Proxying calls to various system services (e.g., PackageManager, BatteryManager, Resources).
 * - Implementing caching mechanisms to avoid redundant expensive IPC calls within the
 *   scope of a single API request.
 * - Adding timing and monitoring around service calls to identify performance bottlenecks.
 * - Unifying service access patterns.
 *
 * A single instance of a [ApiContext] implementation is typically scoped to one
 * incoming API call to the infrastructure.
 */
interface ApiContext {
    fun getString(resId: Int): String
}