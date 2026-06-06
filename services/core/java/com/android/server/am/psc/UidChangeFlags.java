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

package com.android.server.am.psc;

/**
 * Integer bitwise flags used to track what state changed for a UID during OOM adjustment.
 */
public final class UidChangeFlags {
    private UidChangeFlags() {
    }

    public static final int CHANGE_GONE = 1 << 0;
    public static final int CHANGE_IDLE = 1 << 1;
    public static final int CHANGE_ACTIVE = 1 << 2;
    public static final int CHANGE_CACHED = 1 << 3;
    public static final int CHANGE_UNCACHED = 1 << 4;
    public static final int CHANGE_CAPABILITY = 1 << 5;
    public static final int CHANGE_PROCADJ = 1 << 6;
    public static final int CHANGE_PROCSTATE = 1 << 31;
}
