/*
 * Copyright (C) 2022 The Android Open Source Project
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

package com.android.compose.test

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertPositionInRootIsEqualTo as androidxAssertPositionInRootIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

fun SemanticsNodeInteraction.assertSizeIsEqualTo(
    expectedWidth: Dp,
    expectedHeight: Dp = expectedWidth,
    tolerance: Dp = defaultTolerance(),
): SemanticsNodeInteraction {
    assertWidthIsEqualTo(expectedWidth, tolerance)
    assertHeightIsEqualTo(expectedHeight, tolerance)
    return this
}

// TODO(b/545673912): Use the androix version once they update the default tolerance
fun SemanticsNodeInteraction.assertPositionInRootIsEqualTo(
    expectedLeft: Dp,
    expectedTop: Dp,
    tolerance: Dp = defaultTolerance(),
): SemanticsNodeInteraction {
    return androidxAssertPositionInRootIsEqualTo(expectedLeft, expectedTop, tolerance)
}

private fun SemanticsNodeInteraction.defaultTolerance(): Dp {
    val density = fetchSemanticsNode().layoutInfo.density
    return if (density.density % 1f == 0f) {
        0.5.dp
    } else {
        // A rounding error may occur with fractional densities. The 0.5dp
        // default tolerance in assert*IsEqualTo is less than 1px at densities
        // below 2.0f (320dpi). Setting the tolerance to the maximum of 0.5dp
        // and 1px ensures it accounts for rounding at all screen densities.
        // The extra 0.1px accounts for truncation in floating point division.
        maxOf(0.5.dp, with(density) { 1.1f.toDp() })
    }
}
