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

import android.app.WallpaperColors.HINT_SUPPORTS_DARK_THEME
import android.content.Context
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.Color
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.domain.interactor.ShortWhisperSceneInteractor
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.ImageLoaderDimensions
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.agenticon.shared.model.WhisperDismissReason
import com.android.systemui.agenticon.ui.model.WhisperBackground
import com.android.systemui.dagger.qualifiers.UiBackground
import com.android.systemui.display.dagger.PerDisplaySingleton
import com.android.systemui.graphics.ImageLoader
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.wallpaper.WallpaperColorsWrapper
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlinx.coroutines.withContext

@PerDisplaySingleton
class ShortWhisperSceneViewModelImpl
@Inject
constructor(
    private val interactor: ShortWhisperSceneInteractor,
    private val agentIconInteractor: AgentIconInteractor,
    private val agentIconViewModelHelper: AgentIconViewModelHelper,
    private val imageLoader: ImageLoader,
    private val wallpaperColorsWrapper: WallpaperColorsWrapper,
    @UiBackground private val uiBackgroundCoroutineContext: CoroutineContext,
    @AgentIconLog logBuffer: LogBuffer,
) : ShortWhisperSceneViewModel {
    private val logger = Logger(logBuffer, tag = "WhisperVM")

    override val mainContent: EventMainContentModel?
        get() = interactor.mainContent

    override val background: UntrustedIconModel?
        get() = interactor.background

    override val contentDescription: CharSequence?
        get() = interactor.contentDescription

    override val attributionCallback: (() -> Unit)?
        get() = interactor.attributionCallback

    override val hasClickAction: Boolean
        get() = interactor.clickAction != null

    override val currentTimeout: Duration
        get() = interactor.currentTimeout ?: AgentIconConfig.Whisper.Contextual.timeout

    override fun launchAgentClickAction(bounds: Rect?) {
        interactor.clickAction?.let {
            val clickActionLaunched =
                when (it) {
                    is EventClickAction.PendingIntent ->
                        agentIconViewModelHelper.launchAgentIntent(it.pendingIntent, bounds)
                    is EventClickAction.Callback -> {
                        it.callback.invoke()
                        true
                    }
                }
            if (clickActionLaunched) {
                interactor.logClick()
                dismiss(reason = WhisperDismissReason.USER_CLICK)
            }
        }
    }

    override suspend fun loadBackground(
        context: Context,
        dimensions: ImageLoaderDimensions,
    ): WhisperBackground {
        val background = interactor.background ?: return WhisperBackground.Default
        val drawable =
            background.loadDrawable(
                context,
                imageLoader,
                uiBackgroundCoroutineContext,
                dimensions,
                // Hardware bitmaps aren't supported by [WallpaperColors], so always use software
                // bitmaps here. See b/540820485.
                allocator = ImageDecoder.ALLOCATOR_SOFTWARE,
                preferMonochromeIfAdaptive = false,
            ) ?: return WhisperBackground.Default
        return withContext(uiBackgroundCoroutineContext) {
            val wallpaperColors =
                try {
                    wallpaperColorsWrapper.fromDrawableOptimized(drawable)
                } catch (e: Exception) {
                    logger.e({ "Could not create WallpaperColors from whisper background" }, e) {}
                    null
                }

            if (wallpaperColors != null) {
                val contrastingTextColor =
                    if ((wallpaperColors.colorHints and HINT_SUPPORTS_DARK_THEME) != 0) {
                        Color.White
                    } else {
                        Color.Black
                    }
                WhisperBackground.Custom(drawable, contrastingTextColor)
            } else {
                logger.w({
                    "Color couldn't be extracted from whisper background; using default"
                }) {}
                WhisperBackground.Default
            }
        }
    }

    override suspend fun loadIconDrawable(
        context: Context,
        icon: UntrustedIconModel,
        dimensions: ImageLoaderDimensions,
    ): Drawable? {
        return icon.loadDrawable(
            context = context,
            imageLoader = imageLoader,
            coroutineContext = uiBackgroundCoroutineContext,
            dimensions = dimensions,
            preferMonochromeIfAdaptive = false,
        )
    }

    override fun dismiss(reason: WhisperDismissReason) {
        agentIconInteractor.dismissWhisper(reason = reason)
    }
}
