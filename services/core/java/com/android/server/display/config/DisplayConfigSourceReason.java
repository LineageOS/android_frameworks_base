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

package com.android.server.display.config;

import java.util.ArrayList;
import java.util.List;

/**
 * Stores data about the final source and the exact chain of reasons/transitions
 * of a specific display configuration parameter.
 */
public record DisplayConfigSourceReason(int flags) {
    // === 1. Source Flags (0x1 - 0xF) ===
    public static final int SOURCE_UNKNOWN = 0x0;
    public static final int SOURCE_DISPLAY_XML = 0x1;
    public static final int SOURCE_GLOBAL_XML = 0x2;
    public static final int SOURCE_DEFAULT = 0x4;

    // === 2. Reason Flags (0x10 - 0xF00) ===
    // Specific bits for each check, in the logical fallback order (Idle -> Display -> Global)
    public static final int REASON_NONE = 0x0;

    // Idle Level
    public static final int REASON_IDLE_MISSING = 0x10;
    public static final int REASON_IDLE_INVALID = 0x20;

    // Display Level
    public static final int REASON_DISPLAY_MISSING = 0x40;
    public static final int REASON_DISPLAY_INVALID = 0x80;

    // Global Level
    public static final int REASON_GLOBAL_MISSING = 0x100;
    public static final int REASON_GLOBAL_INVALID = 0x200;

    public DisplayConfigSourceReason(int source, int reason) {
        this(source | reason);
    }

    @Override
    public String toString() {
        List<String> parts = new ArrayList<>();

        // Source String
        if ((flags & SOURCE_DISPLAY_XML) != 0) {
            parts.add("src:display_xml");
        } else if ((flags & SOURCE_GLOBAL_XML) != 0) {
            parts.add("src:global_xml");
        } else if ((flags & SOURCE_DEFAULT) != 0) {
            parts.add("src:default");
        } else {
            parts.add("src:unknown");
        }

        // Idle Level Reason (if Idle fails, it falls back to Normal values)
        if ((flags & REASON_IDLE_MISSING) != 0) {
            parts.add("display_xml:IDLE_MISSING");
        }
        if ((flags & REASON_IDLE_INVALID) != 0) {
            parts.add("display_xml:IDLE_INVALID");
        }

        // Display Level Reason (if Display fails, it falls back to Global/Default)
        if ((flags & REASON_DISPLAY_MISSING) != 0) {
            if ((flags & REASON_IDLE_MISSING) != 0 || (flags & REASON_IDLE_INVALID) != 0) {
                parts.add("display_xml:NORMAL_MISSING");
            } else {
                parts.add("display_xml:MISSING");
            }
        }
        if ((flags & REASON_DISPLAY_INVALID) != 0) {
            if ((flags & REASON_IDLE_MISSING) != 0 || (flags & REASON_IDLE_INVALID) != 0) {
                parts.add("display_xml:NORMAL_INVALID");
            } else {
                parts.add("display_xml:INVALID");
            }
        }

        // Global Level Reason (if Global fails, it falls back to Default)
        if ((flags & REASON_GLOBAL_MISSING) != 0) {
            parts.add("global_xml:MISSING");
        }
        if ((flags & REASON_GLOBAL_INVALID) != 0) {
            parts.add("global_xml:INVALID");
        }

        return String.join(", ", parts);
    }
}
