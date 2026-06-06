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

package com.android.compose.animation.scene.delicateapi

/**
 * Marks declarations in the Scene Transition Layout (STL) framework that are **delicate** — they
 * have limited use-cases and must be used with extreme care in general application code.
 *
 * Delicate APIs typically involve deep integration with internal scene state machines, layout
 * passes, or highly specific transition coroutine lifecycles. Misusing a delicate API can lead to
 * severe side effects, such as permanently stalled transitions, orphaned UI states, or memory
 * leaks.
 *
 * Any use of a declaration marked with `@DelicateStlApi` must be carefully reviewed to ensure it is
 * properly scoped and that its completion or cancellation is predictably handled.
 */
@MustBeDocumented
@Retention(value = AnnotationRetention.BINARY)
@RequiresOptIn(
    level = RequiresOptIn.Level.ERROR,
    message =
        "This is a delicate Scene Transition Layout (STL) API and its use requires care. " +
            "Make sure you fully read and understand the documentation of the declaration " +
            "that is marked as a delicate API.",
)
annotation class DelicateStlApi
