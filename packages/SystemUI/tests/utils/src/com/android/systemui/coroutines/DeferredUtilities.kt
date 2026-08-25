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

package com.android.systemui.coroutines

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi

fun Deferred<*>.assertNotCompleted() {
    assertThat(isCompleted).isFalse()
}

fun Deferred<*>.assertCompleted() {
    assertThat(isCompleted).isTrue()
}

@OptIn(ExperimentalCoroutinesApi::class)
fun <T> Deferred<T>.assertCompletedWithValue(expected: T) {
    assertThat(isCompleted).isTrue()
    assertThat(getCompleted()).isEqualTo(expected)
}

@OptIn(ExperimentalCoroutinesApi::class)
fun Deferred<Boolean>.assertCompletedWithTrue() {
    assertThat(isCompleted).isTrue()
    assertThat(getCompleted()).isTrue()
}

@OptIn(ExperimentalCoroutinesApi::class)
fun Deferred<Boolean>.assertCompletedWithFalse() {
    assertThat(isCompleted).isTrue()
    assertThat(getCompleted()).isFalse()
}
