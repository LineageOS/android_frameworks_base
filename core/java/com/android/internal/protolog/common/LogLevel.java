/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.internal.protolog.common;

import android.ravenwood.annotation.RavenwoodKeepWholeClass;

@RavenwoodKeepWholeClass
public enum LogLevel {
    // Ordered by increasing severity. We rely on the natural order or ordinal value to determine
    // from which level to log.
    VERBOSE("v", 2, 1),
    DEBUG("d", 1, 2),
    INFO("i", 3, 3),
    WARN("w", 4, 4),
    ERROR("e", 5, 5),
    WTF("wtf", 6, 6);

    public final String shortCode;
    public final int protoMessageId;
    public final int nativeLevel;

    LogLevel(String shortCode, int protoMessageId, int nativeLevel) {
        this.shortCode = shortCode;
        this.protoMessageId = protoMessageId;
        this.nativeLevel = nativeLevel;
    }
}
