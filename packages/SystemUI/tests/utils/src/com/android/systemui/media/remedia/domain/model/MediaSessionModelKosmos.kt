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

package com.android.systemui.media.remedia.domain.model

import com.android.internal.logging.InstanceId
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.media.remedia.shared.model.AppIconType
import com.android.systemui.media.remedia.shared.model.MediaAppIconModel
import com.android.systemui.media.remedia.shared.model.MediaCardActionButtonLayout
import com.android.systemui.media.remedia.shared.model.MediaColorScheme
import com.android.systemui.media.remedia.shared.model.MediaSessionState

val Kosmos.fakeMediaSessionModel: MediaSessionModel by Fixture {
    FakeMediaSessionModel(InstanceId.fakeInstanceId(123))
}

fun Kosmos.fakeMediaSessionModel(
    key: InstanceId = InstanceId.fakeInstanceId(123)
): MediaSessionModel = FakeMediaSessionModel(key)

class FakeMediaSessionModel(
    override val key: InstanceId = InstanceId.fakeInstanceId(123),
    override val uid: Int = 1,
    override val packageName: String = "com.pkg",
    override val appName: String = "App",
    override val appIconModel: MediaAppIconModel =
        MediaAppIconModel(Icon.Resource(123, null), AppIconType.COLORIZED),
    override val background: Icon? = null,
    override val colorScheme: MediaColorScheme? = null,
    override val title: String = "Title",
    override val subtitle: String = "Subtitle",
    override val contentDescription: String = "Content Description",
    override val isExplicit: Boolean = true,
    override val onClick: (Expandable?) -> Unit = {},
    override val isActive: Boolean = true,
    override val canBeHidden: Boolean = true,
    override val canShowSeekbar: Boolean = true,
    override val canBeScrubbed: Boolean = true,
    override val state: MediaSessionState = MediaSessionState.Playing,
    override val positionMs: Long = 0L,
    override val durationMs: Long = 100L,
    override val seekbarContentDescription: String = "",
    override val outputDevice: MediaOutputDeviceModel =
        MediaOutputDeviceModel(
            name = "Phone",
            icon = Icon.Resource(123, null),
            isInProgress = false,
            onClick = { _, _ -> },
        ),
    override val suggestedOutputDevice: MediaOutputDeviceModel? = null,
    override val actionButtonLayout: MediaCardActionButtonLayout =
        MediaCardActionButtonLayout.SecondaryActionsOnly(emptyList()),
    override val playPauseAction: MediaActionModel = MediaActionModel.None,
    override val leftAction: MediaActionModel = MediaActionModel.None,
    override val rightAction: MediaActionModel = MediaActionModel.None,
    override val additionalActions: List<MediaActionModel.Action> = emptyList(),
    override val onSessionVisible: (Boolean) -> Unit = {},
) : MediaSessionModel
