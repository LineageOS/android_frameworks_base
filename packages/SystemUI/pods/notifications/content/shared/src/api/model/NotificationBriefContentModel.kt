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

package com.android.systemui.notifications.content.shared.model

import com.android.systemui.notifications.content.shared.toRedactedString
import com.android.systemui.notifications.shared.ImageModel

/**
 * The content extracted from a [Notification][android.app.Notification] needed to render a
 * notification brief.
 */
data class NotificationBriefContentModel(
    val title: CharSequence?,
    val text: CharSequence?,
    val icon: ImageModel?,
) {
    fun toRedactedString(): String =
        instanceString("title" to title, "text" to text, "icon" to icon?.toRedactedString())
}

private fun Any.instanceString(vararg args: Pair<String, Any?>): String =
    instanceString(className = this::class.simpleName ?: this::class.toString(), args = args)

private fun instanceString(className: String, vararg args: Pair<String, Any?>): String =
    buildString {
        append(className)
        args.joinTo(this, separator = ", ", prefix = "(", postfix = ")")
    }
