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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val Dashboard2Gear: ImageVector
    get() {
        if (_Dashboard2Gear != null) {
            return _Dashboard2Gear!!
        }
        _Dashboard2Gear =
            ImageVector.Builder(
                    name = "Dashboard2Gear",
                    defaultWidth = 24.dp,
                    defaultHeight = 24.dp,
                    viewportWidth = 960f,
                    viewportHeight = 960f,
                )
                .apply {
                    path(fill = SolidColor(Color.White)) {
                        moveTo(624f, 796f)
                        lineTo(595f, 805f)
                        quadTo(582f, 809f, 569.5f, 804f)
                        quadTo(557f, 799f, 550f, 788f)
                        lineTo(542f, 774f)
                        quadTo(535f, 762f, 537f, 748f)
                        quadTo(539f, 734f, 550f, 725f)
                        lineTo(572f, 706f)
                        quadTo(570f, 693f, 570f, 680f)
                        quadTo(570f, 667f, 572f, 654f)
                        lineTo(550f, 635f)
                        quadTo(539f, 626f, 537f, 612.5f)
                        quadTo(535f, 599f, 542f, 587f)
                        lineTo(551f, 572f)
                        quadTo(558f, 561f, 570f, 556f)
                        quadTo(582f, 551f, 595f, 555f)
                        lineTo(624f, 564f)
                        quadTo(635f, 556f, 645.5f, 550.5f)
                        quadTo(656f, 545f, 668f, 540f)
                        lineTo(674f, 511f)
                        quadTo(677f, 497f, 687.5f, 488.5f)
                        quadTo(698f, 480f, 712f, 480f)
                        lineTo(728f, 480f)
                        quadTo(742f, 480f, 752.5f, 489f)
                        quadTo(763f, 498f, 766f, 512f)
                        lineTo(772f, 540f)
                        quadTo(784f, 545f, 794.5f, 550.5f)
                        quadTo(805f, 556f, 816f, 564f)
                        lineTo(845f, 555f)
                        quadTo(858f, 551f, 870.5f, 556f)
                        quadTo(883f, 561f, 890f, 572f)
                        lineTo(898f, 586f)
                        quadTo(905f, 598f, 903f, 612f)
                        quadTo(901f, 626f, 890f, 635f)
                        lineTo(868f, 654f)
                        quadTo(870f, 667f, 870f, 680f)
                        quadTo(870f, 693f, 868f, 706f)
                        lineTo(890f, 725f)
                        quadTo(901f, 734f, 903f, 747.5f)
                        quadTo(905f, 761f, 898f, 773f)
                        lineTo(889f, 788f)
                        quadTo(882f, 799f, 870f, 804f)
                        quadTo(858f, 809f, 845f, 805f)
                        lineTo(816f, 796f)
                        quadTo(805f, 804f, 794.5f, 809.5f)
                        quadTo(784f, 815f, 772f, 820f)
                        lineTo(766f, 849f)
                        quadTo(763f, 863f, 752.5f, 871.5f)
                        quadTo(742f, 880f, 728f, 880f)
                        lineTo(712f, 880f)
                        quadTo(698f, 880f, 687.5f, 871f)
                        quadTo(677f, 862f, 674f, 848f)
                        lineTo(668f, 820f)
                        quadTo(656f, 815f, 645.5f, 809.5f)
                        quadTo(635f, 804f, 624f, 796f)
                        close()

                        moveTo(776.5f, 736.5f)
                        quadTo(800f, 713f, 800f, 680f)
                        quadTo(800f, 647f, 776.5f, 623.5f)
                        quadTo(753f, 600f, 720f, 600f)
                        quadTo(687f, 600f, 663.5f, 623.5f)
                        quadTo(640f, 647f, 640f, 680f)
                        quadTo(640f, 713f, 663.5f, 736.5f)
                        quadTo(687f, 760f, 720f, 760f)
                        quadTo(753f, 760f, 776.5f, 736.5f)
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

        return _Dashboard2Gear!!
    }

private var _Dashboard2Gear: ImageVector? = null
