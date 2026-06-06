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

package com.android.systemui.common.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val Dashboard2Edit: ImageVector
    get() {
        if (_Dashboard2Edit != null) {
            return _Dashboard2Edit!!
        }
        _Dashboard2Edit =
            ImageVector.Builder(
                    name = "Dashboard2Edit",
                    defaultWidth = 24.dp,
                    defaultHeight = 24.dp,
                    viewportWidth = 960f,
                    viewportHeight = 960f,
                )
                .apply {
                    path(
                        fill = SolidColor(Color.White),
                        fillAlpha = 1.0f,
                        stroke = null,
                        strokeAlpha = 1.0f,
                        strokeLineWidth = 1.0f,
                        strokeLineCap = StrokeCap.Butt,
                        strokeLineJoin = StrokeJoin.Miter,
                        strokeLineMiter = 1.0f,
                        pathFillType = PathFillType.NonZero,
                    ) {
                        moveTo(560f, 840f)
                        lineTo(560f, 774f)
                        quadTo(560f, 766f, 563f, 758.5f)
                        quadTo(566f, 751f, 572f, 745f)
                        lineTo(781f, 537f)
                        quadTo(790f, 528f, 801f, 524f)
                        quadTo(812f, 520f, 823f, 520f)
                        quadTo(835f, 520f, 846f, 524.5f)
                        quadTo(857f, 529f, 866f, 538f)
                        lineTo(903f, 575f)
                        quadTo(911f, 584f, 915.5f, 595f)
                        quadTo(920f, 606f, 920f, 617f)
                        quadTo(920f, 628f, 916f, 639.5f)
                        quadTo(912f, 651f, 903f, 660f)
                        lineTo(695f, 868f)
                        quadTo(689f, 874f, 681.5f, 877f)
                        quadTo(674f, 880f, 666f, 880f)
                        lineTo(600f, 880f)
                        quadTo(583f, 880f, 571.5f, 868.5f)
                        quadTo(560f, 857f, 560f, 840f)
                        close()

                        moveTo(823f, 656f)
                        lineTo(860f, 617f)
                        lineTo(823f, 580f)
                        lineTo(785f, 618f)
                        lineTo(823f, 656f)
                        close()

                        moveTo(440f, 400f)
                        lineTo(440f, 200f)
                        quadTo(440f, 183f, 451.5f, 171.5f)
                        quadTo(463f, 160f, 480f, 160f)
                        lineTo(840f, 160f)
                        quadTo(857f, 160f, 868.5f, 171.5f)
                        quadTo(880f, 183f, 880f, 200f)
                        lineTo(880f, 400f)
                        quadTo(880f, 417f, 868.5f, 428.5f)
                        quadTo(857f, 440f, 840f, 440f)
                        lineTo(480f, 440f)
                        quadTo(463f, 440f, 451.5f, 428.5f)
                        quadTo(440f, 417f, 440f, 400f)
                        close()

                        moveTo(80f, 760f)
                        lineTo(80f, 560f)
                        quadTo(80f, 543f, 91.5f, 531.5f)
                        quadTo(103f, 520f, 120f, 520f)
                        lineTo(440f, 520f)
                        quadTo(457f, 520f, 468.5f, 531.5f)
                        quadTo(480f, 543f, 480f, 560f)
                        lineTo(480f, 760f)
                        quadTo(480f, 777f, 468.5f, 788.5f)
                        quadTo(457f, 800f, 440f, 800f)
                        lineTo(120f, 800f)
                        quadTo(103f, 800f, 91.5f, 788.5f)
                        quadTo(80f, 777f, 80f, 760f)
                        close()

                        moveTo(80f, 400f)
                        lineTo(80f, 200f)
                        quadTo(80f, 183f, 91.5f, 171.5f)
                        quadTo(103f, 160f, 120f, 160f)
                        lineTo(320f, 160f)
                        quadTo(337f, 160f, 348.5f, 171.5f)
                        quadTo(360f, 183f, 360f, 200f)
                        lineTo(360f, 400f)
                        quadTo(360f, 417f, 348.5f, 428.5f)
                        quadTo(337f, 440f, 320f, 440f)
                        lineTo(120f, 440f)
                        quadTo(103f, 440f, 91.5f, 428.5f)
                        quadTo(80f, 417f, 80f, 400f)
                        close()
                    }
                }
                .build()
        return _Dashboard2Edit!!
    }

private var _Dashboard2Edit: ImageVector? = null
