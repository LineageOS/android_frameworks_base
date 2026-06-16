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

package com.android.wm.shell.desktopmode;

/** Result of moving a task to a desk. */
@Backing(type="int")
enum MoveToDeskResultType {
    /** The task was successfully moved to the desk. */
    SUCCESS = 0,
    /** The move operation failed due to an unknown error. */
    FAILURE = 1,
    /** The task to be moved could not be found. */
    FAILURE_TASK_NOT_FOUND = 2,
    /** The target desk could not be found. */
    FAILURE_DESK_NOT_FOUND = 3,
}
