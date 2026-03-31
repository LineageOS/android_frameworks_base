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

package com.android.systemui.notifications.content.ui.viewmodel

import android.graphics.drawable.Drawable
import android.service.notification.StatusBarNotification
import com.android.systemui.notifications.content.ui.shared.model.NotificationIconModel

/** ViewModel representing the content of a notification view. */
public interface NotificationContentViewModel {
    /**
     * A circular icon identifying the notification - this can be the launcher icon of the app that
     * posted the notification, or the "small icon" set by the developer (which is also used to
     * display the notification in the status bar).
     */
    public val icon: NotificationIconModel
    /** The "large icon" shown on the top end of the notification beside the expander. */
    public val largeIcon: Drawable?

    /** The title of the notification, emphasized in the content. */
    public fun title(expanded: Boolean): String?

    /** The content text of the notification, shown below the title. */
    public fun text(expanded: Boolean): String?

    /**
     * Fields that appear in the top line of the notification, in the order that they appear (when
     * present). Note that these have a built-in priority associated with them, so if we cannot fit
     * all of them in the available space, the lower priority ones may be shrunk or even hidden.
     */
    public fun appName(expanded: Boolean): String?

    public val headerTextSecondary: String?
    public val headerText: String?
    public val verificationIcon: Drawable?
    public val verificationText: String?

    /** How many lines of text can be displayed for the content [text] */
    public fun maxContentLines(expanded: Boolean): Int

    /**
     * The maximum aspect ratio that the large icon supports. The height of the large icon is fixed,
     * so this determines its maximum width relative to that.
     */
    public val maxLargeIconAspectRatio: Float

    public interface Factory {
        public fun create(sbn: StatusBarNotification): NotificationContentViewModel
    }
}
