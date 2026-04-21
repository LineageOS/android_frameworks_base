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

package com.android.server.vibrator;

import android.os.SystemClock;

/**
 * Interface for a clock that provides uptime in milliseconds.
 */
interface VibrationClock {
    /** Returns {@link SystemClock#uptimeMillis()}. */
    long uptimeMillis();

    /** Returns {@link System#currentTimeMillis()}. */
    long currentTimeMillis();

    /** Default implementation of {@link VibrationClock} using {@link SystemClock}. */
    class Default implements VibrationClock {
        @Override
        public long uptimeMillis() {
            return SystemClock.uptimeMillis();
        }

        @Override
        public long currentTimeMillis() {
            return System.currentTimeMillis();
        }
    }
}
