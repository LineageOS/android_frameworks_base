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
                fields =
                    listOf(
                        NonInstrumentableType.Field(
                            "left",
                            "com.android.internal.tracing.winscope.protos.Insets.InsetsProto.LEFT",
                            isFinal = true,
                        ),
                        NonInstrumentableType.Field(
                            "top",
                            "com.android.internal.tracing.winscope.protos.Insets.InsetsProto.TOP",
                            isFinal = true,
                        ),
                        NonInstrumentableType.Field(
                            "right",
                            "com.android.internal.tracing.winscope.protos.Insets.InsetsProto.RIGHT",
                            isFinal = true,
                        ),
                        NonInstrumentableType.Field(
                            "bottom",
                            "com.android.internal.tracing.winscope.protos.Insets.InsetsProto.BOTTOM",
                            isFinal = true,
                        ),
                    ),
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
                            "com.android.internal.tracing.winscope.protos.Rect.RectProto.LEFT",
                            isFinal = false,
                        ),
                        NonInstrumentableType.Field(
                            "top",
                            "com.android.internal.tracing.winscope.protos.Rect.RectProto.TOP",
                            isFinal = false,
                        ),
                        NonInstrumentableType.Field(
                            "right",
                            "com.android.internal.tracing.winscope.protos.Rect.RectProto.RIGHT",
                            isFinal = false,
                        ),
                        NonInstrumentableType.Field(
                            "bottom",
                            "com.android.internal.tracing.winscope.protos.Rect.RectProto.BOTTOM",
                            isFinal = false,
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
                            "com.android.internal.tracing.winscope.protos.Point.PointProto.X",
                            isFinal = false,
                        ),
                        NonInstrumentableType.Field(
                            "y",
                            "com.android.internal.tracing.winscope.protos.Point.PointProto.Y",
                            isFinal = false,
                        ),
                    ),
            ),
        )
}
