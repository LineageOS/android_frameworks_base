/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.people.prediction.utils;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.text.TextUtils;
import android.util.Slog;

import java.util.concurrent.ThreadLocalRandom;

/** A fluent wrapper around {@link Slog} with support for sampling. */
public final class Logcat {
    @NonNull private final String mTag;

    public Logcat(@NonNull Class<?> enclosingClass) {
        mTag = enclosingClass.getSimpleName();
    }

    @NonNull
    public Logger atDebug() {
        return new DebugLogger();
    }

    @NonNull
    public Logger atInfo() {
        return new InfoLogger();
    }

    @NonNull
    public Logger atWarn() {
        return new WarnLogger();
    }

    @NonNull
    public Logger atError() {
        return new ErrorLogger();
    }

    /** Logging helper that accepts optional actions fluently, e.g. add cause or enable sampling. */
    public abstract sealed class Logger {
        @Nullable protected Throwable mCause = null;
        private double mSampleRate = 0;

        protected Logger() {}

        @NonNull
        public final Logger withCause(@NonNull Throwable cause) {
            mCause = cause;
            return this;
        }

        @NonNull
        public final Logger sampled(double rate) {
            mSampleRate = rate;
            return this;
        }

        @NonNull
        public final Logger sampled() {
            return sampled(0.01);
        }

        public final int log(@NonNull String message, Object... args) {
            if (mSampleRate > 0 && mSampleRate < 1.0) {
                if (ThreadLocalRandom.current().nextDouble() > mSampleRate) {
                    return 0;
                }
            }
            return log(mTag, TextUtils.formatSimple(message, args));
        }

        protected abstract int log(@NonNull String tag, @NonNull String msg);
    }

    private final class DebugLogger extends Logger {
        @Override
        protected int log(@NonNull String tag, @NonNull String msg) {
            return mCause == null ? Slog.d(tag, msg) : Slog.d(tag, msg, mCause);
        }
    }

    private final class InfoLogger extends Logger {
        @Override
        protected int log(@NonNull String tag, @NonNull String msg) {
            return mCause == null ? Slog.i(tag, msg) : Slog.i(tag, msg, mCause);
        }
    }

    private final class WarnLogger extends Logger {
        @Override
        protected int log(@NonNull String tag, @NonNull String msg) {
            return mCause == null ? Slog.w(tag, msg) : Slog.w(tag, msg, mCause);
        }
    }

    private final class ErrorLogger extends Logger {
        @Override
        protected int log(@NonNull String tag, @NonNull String msg) {
            return mCause == null ? Slog.e(tag, msg) : Slog.e(tag, msg, mCause);
        }
    }
}
