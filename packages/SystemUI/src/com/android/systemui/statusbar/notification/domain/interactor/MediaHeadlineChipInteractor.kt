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

package com.android.systemui.statusbar.notification.domain.interactor

import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.media.remedia.domain.model.MediaSessionModel
import com.android.systemui.notifications.visualalerts.headsup.data.repository.HeadsUpRepository
import javax.inject.Inject

/** Interactor for handling interactions with the Media chip in the Headline. */
@SysUISingleton
class MediaHeadlineChipInteractor @Inject constructor(private val headsUpRepo: HeadsUpRepository) {
    /** Handles the click event on the Media chip. */
    fun onClicked(session: MediaSessionModel) {
        headsUpRepo.showMediaAlert(session)
    }
}
