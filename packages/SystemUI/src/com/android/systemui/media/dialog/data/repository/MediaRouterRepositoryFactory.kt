/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.media.dialog.data.repository

import android.media.session.MediaSession
import android.os.UserHandle
import com.android.systemui.media.controls.util.LocalMediaManagerFactory
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope

/**
 * Factory class for creating instances of [MediaRouterRepository].
 *
 * This class acts as a bridge between the ViewModel and the repository, handling the creation of
 * [com.android.settingslib.media.LocalMediaManager] so that calling ViewModels remain isolated from
 * internal media management details.
 */
class MediaRouterRepositoryFactory
@Inject
constructor(
    private val localMediaManagerFactory: LocalMediaManagerFactory,
    private val repositoryFactory: MediaRouterRepository.Factory,
) {
    /**
     * Creates a [MediaRouterRepository].
     *
     * @param packageName The name of the package to manage media routing for.
     * @param token The media session token, if any.
     * @param userHandle The user handle for whom the routing is being managed.
     * @param scope The coroutine scope to use for the repository's data streams.
     * @return A new instance of [MediaRouterRepository].
     */
    fun create(
        packageName: String?,
        token: MediaSession.Token?,
        userHandle: UserHandle,
        scope: CoroutineScope,
    ): MediaRouterRepository {
        val localMediaManager =
            if (packageName != null) {
                localMediaManagerFactory.createForAppRouting(userHandle, packageName, token)
            } else {
                localMediaManagerFactory.createForSystemRouting(userHandle)
            }

        return repositoryFactory.create(userHandle, localMediaManager, scope)
    }
}
