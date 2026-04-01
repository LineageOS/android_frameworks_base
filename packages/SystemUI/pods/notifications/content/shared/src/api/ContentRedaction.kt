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

package com.android.systemui.notifications.content.shared

import android.app.Notification
import android.app.Notification.ResolvedCompactContent
import com.android.systemui.notifications.content.shared.model.PromotedNotificationContentModel.NotifIcon
import com.android.systemui.notifications.shared.ImageModel
import com.android.systemui.notifications.shared.ImageResult
import com.android.systemui.notifications.shared.LazyImage

internal fun ImageModel.toRedactedString(): String =
    when (this) {
        is LazyImage -> this.toRedactedString()
        else -> this.toString()
    }

internal fun LazyImage.toRedactedString(): String =
    "LazyImage(" +
        "icon=[${icon.javaClass.simpleName}], " +
        "sizeClass=$sizeClass, " +
        "transform=$transform, " +
        "result=${result?.toRedactedString()})"

internal fun ImageResult.toRedactedString(): String =
    when (this) {
        is ImageResult.Empty -> this.toString()
        is ImageResult.Image -> "Image(drawable=[${drawable.javaClass.simpleName}])"
    }

internal fun CharSequence.toRedactedString(): String = "[$length]"

internal fun NotifIcon.toRedactedString(): String =
    when (this) {
        is NotifIcon.SmallIcon -> "SmallIcon(${imageModel.toRedactedString()})"
        is NotifIcon.AppIcon -> "AppIcon([${drawable.javaClass.simpleName}])"
    }

internal fun ResolvedCompactContent.toRedactedString(): String =
    when (this) {
        is Notification.ResolvedBasicCompactContent -> this.toRedactedString()
        else -> "${this::class.qualifiedName} (missing toRedactedString)"
    }

internal fun Notification.ResolvedBasicCompactContent.toRedactedString(): String =
    ("ResolvedBasicCompactContent(" +
        "icon=${this.icon}, " +
        "text=${this.text?.toRedactedString()})")

internal fun Notification.Metric.MetricValue.toRedactedString(): String = this::class.simpleName!!
