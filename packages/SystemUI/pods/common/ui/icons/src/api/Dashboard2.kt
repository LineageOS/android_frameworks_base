/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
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

val Dashboard2: ImageVector
    get() {
        if (_Dashboard2 != null) {
            return _Dashboard2!!
        }
        _Dashboard2 =
            ImageVector.Builder(
                    name = "Dashboard2",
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
                        moveTo(640f, 800f)
                        quadTo(623f, 800f, 611.5f, 788.5f)
                        quadTo(600f, 777f, 600f, 760f)
                        lineTo(600f, 560f)
                        quadTo(600f, 543f, 611.5f, 531.5f)
                        quadTo(623f, 520f, 640f, 520f)
                        lineTo(840f, 520f)
                        quadTo(857f, 520f, 868.5f, 531.5f)
                        quadTo(880f, 543f, 880f, 560f)
                        lineTo(880f, 760f)
                        quadTo(880f, 777f, 868.5f, 788.5f)
                        quadTo(857f, 800f, 840f, 800f)
                        lineTo(640f, 800f)
                        close()

                        moveTo(480f, 440f)
                        quadTo(463f, 440f, 451.5f, 428.5f)
                        quadTo(440f, 417f, 440f, 400f)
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
                        close()

                        moveTo(120f, 800f)
                        quadTo(103f, 800f, 91.5f, 788.5f)
                        quadTo(80f, 777f, 80f, 760f)
                        lineTo(80f, 560f)
                        quadTo(80f, 543f, 91.5f, 531.5f)
                        quadTo(103f, 520f, 120f, 520f)
                        lineTo(480f, 520f)
                        quadTo(497f, 520f, 508.5f, 531.5f)
                        quadTo(520f, 543f, 520f, 560f)
                        lineTo(520f, 760f)
                        quadTo(520f, 777f, 508.5f, 788.5f)
                        quadTo(497f, 800f, 480f, 800f)
                        lineTo(120f, 800f)
                        close()

                        moveTo(120f, 440f)
                        quadTo(103f, 440f, 91.5f, 428.5f)
                        quadTo(80f, 417f, 80f, 400f)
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
                        close()
                    }
                }
                .build()
        return _Dashboard2!!
    }

private var _Dashboard2: ImageVector? = null
