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

package com.android.systemui.agenticon.ui.viewmodel

import android.content.Context
import android.graphics.drawable.Drawable
import com.android.systemui.agenticon.domain.interactor.WhisperSceneInteractor
import com.android.systemui.agenticon.shared.model.ImageLoaderDimensions
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.dagger.qualifiers.UiBackground
import com.android.systemui.graphics.ImageLoader
import com.android.systemui.plugins.ActivityStarter
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext

class WhisperSceneViewModelImpl
@Inject
constructor(
    private val interactor: WhisperSceneInteractor,
    private val activityStarter: ActivityStarter,
    private val imageLoader: ImageLoader,
    @UiBackground private val uiBackgroundCoroutineContext: CoroutineContext,
) : WhisperSceneViewModel {
    override val text: String?
        get() = interactor.text

    override val background: UntrustedIconModel?
        get() = interactor.background

    override val leadingIcons: List<UntrustedIconModel>?
        get() = interactor.leadingIcons

    override val trailingIcons: List<UntrustedIconModel>?
        get() = interactor.trailingIcons

    override val contentDescription: CharSequence?
        get() = interactor.contentDescription

    override fun launchAgentIntent() {
        interactor.clickIntent?.let { activityStarter.postStartActivityDismissingKeyguard(it) }
    }

    override suspend fun loadBackgroundDrawable(
        context: Context,
        dimensions: ImageLoaderDimensions,
    ): Drawable? {
        return interactor.background?.loadDrawable(
            context,
            imageLoader,
            uiBackgroundCoroutineContext,
            dimensions,
        )
    }

    override suspend fun loadIconDrawable(
        context: Context,
        icon: UntrustedIconModel,
        dimensions: ImageLoaderDimensions,
    ): Drawable? {
        return icon.loadDrawable(context, imageLoader, uiBackgroundCoroutineContext, dimensions)
    }
}
