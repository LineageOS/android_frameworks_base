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

package com.android.systemui.statusbar.notification.promoted.shared.model

import android.annotation.ElapsedRealtimeLong
import android.app.Notification
import android.app.Notification.Metric.MetricValue
import android.app.Notification.Metric.TimeDifference
import android.app.Notification.SemanticStyle
import android.app.resolvedCompactContent
import android.app.resolvedCompactStopwatchContent
import android.app.resolvedCompactTimerContent
import com.android.systemui.notifications.content.shared.model.PromotedNotificationContentModel
import com.android.systemui.notifications.content.shared.model.PromotedNotificationContentModels
import java.time.Instant

class PromotedNotificationContentBuilder(val key: String) {
    private val sharedBuilder = PromotedNotificationContentModel.Builder(key)

    fun applyToShared(
        block: PromotedNotificationContentModel.Builder.() -> Unit
    ): PromotedNotificationContentBuilder {
        sharedBuilder.apply(block)
        return this
    }

    fun withCompactContent(
        compactContent: Notification.ResolvedCompactContent
    ): PromotedNotificationContentBuilder {
        sharedBuilder.compactContent = compactContent
        return this
    }

    fun withCompactContent(
        metricValue: MetricValue? = null,
        appIcon: Boolean = false,
        @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
    ): PromotedNotificationContentBuilder =
        withCompactContent(
            resolvedCompactContent(
                metricValue = metricValue,
                appIcon = appIcon,
                semanticStyle = semanticStyle,
            )
        )

    fun withCompactContent(
        text: String,
        @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
        appIcon: Boolean = false,
    ): PromotedNotificationContentBuilder =
        withCompactContent(
            resolvedCompactContent(text = text, semanticStyle = semanticStyle, appIcon = appIcon)
        )

    fun withCompactTimerContent(
        endInstant: Instant,
        @TimeDifference.Format format: Int = TimeDifference.FORMAT_CHRONOMETER,
        @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
        appIcon: Boolean = false,
    ): PromotedNotificationContentBuilder =
        withCompactContent(
            resolvedCompactTimerContent(
                endInstant = endInstant,
                format = format,
                semanticStyle = semanticStyle,
                appIcon = appIcon,
            )
        )

    fun withCompactTimerContent(
        @ElapsedRealtimeLong endElapsedRealtime: Long,
        @TimeDifference.Format format: Int = TimeDifference.FORMAT_CHRONOMETER,
        @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
        appIcon: Boolean = false,
    ): PromotedNotificationContentBuilder =
        withCompactContent(
            resolvedCompactTimerContent(
                endElapsedRealtime = endElapsedRealtime,
                format = format,
                semanticStyle = semanticStyle,
                appIcon = appIcon,
            )
        )

    fun withCompactStopwatchContent(
        startInstant: Instant,
        @TimeDifference.Format format: Int = TimeDifference.FORMAT_CHRONOMETER,
        @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
        appIcon: Boolean = false,
    ): PromotedNotificationContentBuilder =
        withCompactContent(
            resolvedCompactStopwatchContent(
                startInstant = startInstant,
                format = format,
                semanticStyle = semanticStyle,
                appIcon = appIcon,
            )
        )

    fun withCompactStopwatchContent(
        @ElapsedRealtimeLong startElapsedRealtime: Long,
        @TimeDifference.Format format: Int = TimeDifference.FORMAT_CHRONOMETER,
        @SemanticStyle semanticStyle: Int = Notification.SEMANTIC_STYLE_UNSPECIFIED,
        appIcon: Boolean = false,
    ): PromotedNotificationContentBuilder =
        withCompactContent(
            resolvedCompactStopwatchContent(
                startElapsedRealtime = startElapsedRealtime,
                format = format,
                semanticStyle = semanticStyle,
                appIcon = appIcon,
            )
        )

    fun build(): PromotedNotificationContentModels {
        if (sharedBuilder.compactContent == null) {
            // PromotedNotificationContentModel MUST have a CompactContent, but many tests aren't
            // interested in that path, so provide a default here if nothing was specified.
            withCompactContent()
        }

        val sharedModel = sharedBuilder.build()
        return PromotedNotificationContentModels(sharedModel, sharedModel)
    }
}
