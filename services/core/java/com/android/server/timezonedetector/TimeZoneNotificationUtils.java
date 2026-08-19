/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.server.timezonedetector;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.Context;
import android.icu.text.DateFormat;
import android.icu.text.ListFormatter;
import android.icu.text.MeasureFormat;
import android.icu.util.Measure;
import android.icu.util.MeasureUnit;
import android.icu.util.TimeZone;
import android.provider.Settings;
import android.text.TextUtils;
import android.timezone.flags.Flags;

import com.android.i18n.timezone.ZoneInfoDb;
import com.android.internal.annotations.VisibleForTesting;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;

/** Utility class for formatting and calculating time zone change notifications. */
final class TimeZoneNotificationUtils {

    private TimeZoneNotificationUtils() {}

    /**
     * Formats a given unix epoch time using the provided {@link DateFormat} in the given
     * {@link TimeZone}.
     */
    static String formatInZone(
            @NonNull DateFormat timeFormat,
            @NonNull TimeZone timeZone,
            long unixEpochTimeMillis) {
        timeFormat.setTimeZone(timeZone);
        return timeFormat.format(unixEpochTimeMillis);
    }

    /**
     * Formats a duration in hours and minutes according to the locale from the given context.
     */
    static String formatDuration(@NonNull Context context, @NonNull Duration duration) {
        long hours = duration.toHours();
        long minutes = duration.toMinutes() % 60;

        Locale locale =
                context.getResources().getConfiguration().getLocales().isEmpty()
                        ? Locale.getDefault()
                        : context.getResources().getConfiguration().getLocales().get(0);
        MeasureFormat mf = MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE);

        if (hours > 0 && minutes > 0) {
            String formattedHours = mf.formatMeasures(new Measure(hours, MeasureUnit.HOUR));
            String formattedMinutes = mf.formatMeasures(new Measure(minutes, MeasureUnit.MINUTE));
            ListFormatter listFormatter =
                    ListFormatter.getInstance(
                            locale, ListFormatter.Type.AND, ListFormatter.Width.WIDE);
            return listFormatter.format(formattedHours, formattedMinutes);
        } else if (hours > 0) {
            return mf.formatMeasures(new Measure(hours, MeasureUnit.HOUR));
        } else {
            return mf.formatMeasures(new Measure(minutes, MeasureUnit.MINUTE));
        }
    }

    /**
     * Represents the time difference between the current time zone and the user's home time zone.
     */
    static final class HomeTimeZoneDifference {
        private final Duration mDuration;
        private final int mDiffMillis;
        private final String mFormattedDuration;

        HomeTimeZoneDifference(
                @NonNull Duration duration, int diffMillis, @Nullable String formattedDuration) {
            mDuration = Objects.requireNonNull(duration);
            mDiffMillis = diffMillis;
            mFormattedDuration = formattedDuration;
        }

        public Duration getDuration() {
            return mDuration;
        }

        public boolean isAhead() {
            return mDiffMillis > 0;
        }

        public boolean isBehind() {
            return mDiffMillis < 0;
        }

        public boolean isSame() {
            return mDiffMillis == 0;
        }

        public @Nullable String getFormattedDuration() {
            return mFormattedDuration;
        }
    }

    /**
     * Calculates the difference between the given current time zone and the home time zone if the
     * home time zone API is enabled and a valid home time zone is set in global settings. Returns
     * {@code null} if home time zone is disabled, unset, or invalid.
     */
    @Nullable
    static HomeTimeZoneDifference calculateHomeTimeZoneDifference(
            @NonNull Context context,
            @NonNull TimeZone currentTimeZone,
            long unixEpochTimeMillis) {
        if (!Flags.enableHomeTimeZoneApi()) {
            return null;
        }

        String homeTimeZoneId =
                Settings.Global.getString(
                        context.getContentResolver(), Settings.Global.HOME_TIME_ZONE_ID);

        if (TextUtils.isEmpty(homeTimeZoneId)) {
            return null;
        }

        if (!ZoneInfoDb.getInstance().hasTimeZone(homeTimeZoneId)) {
            return null;
        }

        TimeZone homeTimeZone = TimeZone.getTimeZone(homeTimeZoneId);
        int currentOffsetMillis = currentTimeZone.getOffset(unixEpochTimeMillis);
        int homeOffsetMillis = homeTimeZone.getOffset(unixEpochTimeMillis);
        int diffMillis = currentOffsetMillis - homeOffsetMillis;

        if (diffMillis == 0) {
            return new HomeTimeZoneDifference(Duration.ZERO, 0, null);
        }

        Duration duration = Duration.ofMillis(Math.abs(diffMillis));
        String formattedDuration = formatDuration(context, duration);
        return new HomeTimeZoneDifference(duration, diffMillis, formattedDuration);
    }
}

