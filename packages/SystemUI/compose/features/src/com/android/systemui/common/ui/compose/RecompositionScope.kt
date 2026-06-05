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

package com.android.systemui.common.ui.compose

import androidx.compose.runtime.Composable

/**
 * Rescopes [content] inside its own "scope" such that the caller isn't recomposed as often as the
 * [content].
 *
 * This utility is useful when wanting to separate logic that recomposes often from logic that's
 * expensive to recompose and doesn't need to be recomposed as often.
 *
 * For example, if some compose logic is reading a snapshot-backed state that changes often, inside
 * a parent that is either expensive or unnecessary to recompose, then wrapping the former inside a
 * [RecompositionScope] can help. What would happen in this case is that the runtime would recompose
 * only the [content] and not the parent that called it.
 *
 * **WARNING:** this works because Unit composables have a restart scope of their own. **DO NOT**
 * make this function return a generic `<R>` or similar (so that you can use it like a let or `with`
 * statement and have it return a `remember`ed `State<T>` or something equally clever) as that would
 * break this contract, and you'll lose the feature of isolating the restart scopes.
 *
 * ```kotlin
 * // Before: SomeOtherExpensiveStuff is recomposed as often as the Text, each
 * // time isEnabled changes value.
 * @Composable
 * fun ExpensiveToRecompose(viewModel: MyViewModel) {
 *     // This will recompose each time isEnabled has a new value.
 *     val isEnabled: Boolean = viewModel.isEnabled
 *     Text(if(isEnabled) "enabled" else "disabled")
 *     // This will also recompose each time isEnabled has a new value, even
 *     // though it doesn't read from that state :(
 *     SomeOtherExpensiveStuff()
 * }
 *
 * // After: when isEnabled is changed, only Text is recomposed.
 * // SomeOtherExpensiveStuff doesn't.
 * @Composable
 * fun ExpensiveToRecompose(viewModel: MyViewModel) {
 *     RecompositionScope {
 *         // This will recompose each time isEnabled has a new value.
 *         val isEnabled: Boolean = viewModel.isEnabled
 *         Text(if(isEnabled) "enabled" else "disabled")
 *     }
 *
 *     // This will not recompose when isEnabled changes :D
 *     SomeOtherExpensiveStuff()
 * }
 * ```
 */
@Composable
fun RecompositionScope(content: @Composable () -> Unit) {
    content()
}
