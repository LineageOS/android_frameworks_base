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

package com.android.changelogging.tool

object Config {
    val NON_INSTRUMENTABLE_TYPES =
        listOf(
            NonInstrumentableType(
                fqn = "android.graphics.Insets",
                changeTracking = ChangeTracking.Immutable,
            ),
            NonInstrumentableType(
                fqn = "android.graphics.Rect",
                changeTracking =
                    ChangeTracking.DirtySet(
                        mutatorMethods =
                            setOf(
                                "set",
                                "setEmpty",
                                "offset",
                                "offsetTo",
                                "inset",
                                "union",
                                "readFromParcel",
                                "sort",
                                "scale",
                                "intersect",
                                "intersectUnchecked",
                                "setIntersect",
                                "readFromProto",
                            )
                    ),
                fields =
                    listOf(
                        NonInstrumentableType.Field(
                            "left",
                            "android.internal.perfetto.protos.Rect.RectProto.LEFT",
                        ),
                        NonInstrumentableType.Field(
                            "top",
                            "android.internal.perfetto.protos.Rect.RectProto.TOP",
                        ),
                        NonInstrumentableType.Field(
                            "right",
                            "android.internal.perfetto.protos.Rect.RectProto.RIGHT",
                        ),
                        NonInstrumentableType.Field(
                            "bottom",
                            "android.internal.perfetto.protos.Rect.RectProto.BOTTOM",
                        ),
                    ),
            ),
            NonInstrumentableType(
                fqn = "android.graphics.Point",
                changeTracking =
                    ChangeTracking.DirtySet(
                        mutatorMethods = setOf("set", "offset", "negate", "readFromParcel")
                    ),
                fields =
                    listOf(
                        NonInstrumentableType.Field(
                            "x",
                            "android.internal.perfetto.protos.Point.PointProto.X",
                        ),
                        NonInstrumentableType.Field(
                            "y",
                            "android.internal.perfetto.protos.Point.PointProto.Y",
                        ),
                    ),
            ),
        )
}
