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

package com.android.dataleakprevention

import javax.inject.Qualifier

/**
 * Qualifies a process-wide [kotlinx.coroutines.CoroutineScope] that lives for the lifetime of the
 * entire application process and executes work on the background dispatcher.
 *
 * **Injected Type:** [kotlinx.coroutines.CoroutineScope]
 *
 * **Use Cases:**
 * - Launching application-wide, persistent background operations that must outlive individual
 *   activities and services (e.g., long-lived caches, global state synchronizers, event listeners).
 * - Jobs started on this scope run until the entire application process terminates and use a
 *   [kotlinx.coroutines.SupervisorJob] so child failures do not cancel sibling tasks.
 */
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class ApplicationBackground

/**
 * Qualifies a [kotlinx.coroutines.CoroutineDispatcher] that represents the shared background
 * dispatcher (typically [kotlinx.coroutines.Dispatchers.IO]).
 *
 * **Injected Type:** [kotlinx.coroutines.CoroutineDispatcher]
 *
 * **Use Cases:**
 * - Context-switching via `withContext(dispatcher)` for blocking I/O, file hashing, or heavy
 *   computations.
 * - Passing as a dependency into scope factories or repository constructors that need to control
 *   which thread pool executes their background tasks.
 * - Unlike [@ApplicationBackground], this does not manage a lifecycle or job hierarchy.
 */
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class Background

/**
 * Qualifies a [kotlinx.coroutines.CoroutineDispatcher] that represents the main execution thread
 * (typically [kotlinx.coroutines.Dispatchers.Main.immediate]).
 *
 * **Injected Type:** [kotlinx.coroutines.CoroutineDispatcher]
 *
 * **Use Cases:**
 * - Switching to the main/UI thread via `withContext(dispatcher)` for UI updates or interacting
 *   with main-thread-bound platform APIs.
 */
@Qualifier @Retention(AnnotationRetention.BINARY) annotation class Main
