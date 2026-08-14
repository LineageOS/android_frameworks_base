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

package android.app

import android.annotation.ElapsedRealtimeLong
import android.app.Notification.Metric.MetricValue
import android.app.Notification.Metric.TimeDifference
import android.app.Notification.ResolvedBasicCompactContent
import android.app.Notification.ResolvedCompactIcon
import android.app.Notification.SemanticStyle
import java.time.Instant

fun resolvedCompactIcon(appIcon: Boolean = false): ResolvedCompactIcon =
    ResolvedCompactIcon(
        if (appIcon) ResolvedCompactIcon.SOURCE_PACKAGE_APP_ICON
        else ResolvedCompactIcon.SOURCE_SMALL_ICON,
        null,
    )

fun resolvedCompactContent(
    metricValue: MetricValue? = null,
    @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
    appIcon: Boolean = false,
): ResolvedBasicCompactContent =
    ResolvedBasicCompactContent(
        /* icon= */ resolvedCompactIcon(appIcon),
        /* text= */ metricValue,
        /* semanticStyle= */ semanticStyle,
    )

fun resolvedCompactContent(
    text: String,
    @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
    appIcon: Boolean = false,
): ResolvedBasicCompactContent =
    resolvedCompactContent(
        metricValue = Notification.Metric.FixedText(text),
        semanticStyle = semanticStyle,
        appIcon = appIcon,
    )

fun resolvedCompactTimerContent(
    endInstant: Instant,
    @TimeDifference.Format format: Int = TimeDifference.FORMAT_CHRONOMETER,
    @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
    appIcon: Boolean = false,
): ResolvedBasicCompactContent =
    resolvedCompactContent(
        metricValue = TimeDifference.forTimer(endInstant, format),
        semanticStyle = semanticStyle,
        appIcon = appIcon,
    )

fun resolvedCompactTimerContent(
    @ElapsedRealtimeLong endElapsedRealtime: Long,
    @TimeDifference.Format format: Int = TimeDifference.FORMAT_CHRONOMETER,
    @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
    appIcon: Boolean = false,
): ResolvedBasicCompactContent =
    resolvedCompactContent(
        metricValue = TimeDifference.forTimer(endElapsedRealtime, format),
        semanticStyle = semanticStyle,
        appIcon = appIcon,
    )

fun resolvedCompactStopwatchContent(
    startInstant: Instant,
    @TimeDifference.Format format: Int = TimeDifference.FORMAT_CHRONOMETER,
    @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
    appIcon: Boolean = false,
): ResolvedBasicCompactContent =
    resolvedCompactContent(
        metricValue = TimeDifference.forStopwatch(startInstant, format),
        semanticStyle = semanticStyle,
        appIcon = appIcon,
    )

fun resolvedCompactStopwatchContent(
    @ElapsedRealtimeLong startElapsedRealtime: Long,
    @TimeDifference.Format format: Int = TimeDifference.FORMAT_CHRONOMETER,
    @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
    appIcon: Boolean = false,
): ResolvedBasicCompactContent =
    resolvedCompactContent(
        metricValue = TimeDifference.forStopwatch(startElapsedRealtime, format),
        semanticStyle = semanticStyle,
        appIcon = appIcon,
    )
