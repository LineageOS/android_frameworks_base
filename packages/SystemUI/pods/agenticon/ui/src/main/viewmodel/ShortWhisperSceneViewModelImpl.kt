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

import android.annotation.WorkerThread
import android.app.WallpaperColors.HINT_SUPPORTS_DARK_THEME
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Bitmap.Config
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.createBitmap
import com.android.internal.annotations.VisibleForTesting
import com.android.systemui.agenticon.domain.interactor.AgentIconInteractor
import com.android.systemui.agenticon.domain.interactor.ShortWhisperSceneInteractor
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.model.AgentIconConfig
import com.android.systemui.agenticon.shared.model.EventClickAction
import com.android.systemui.agenticon.shared.model.EventMainContentModel
import com.android.systemui.agenticon.shared.model.ImageLoaderDimensions
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.agenticon.shared.model.WhisperDismissReason
import com.android.systemui.agenticon.ui.R
import com.android.systemui.agenticon.ui.model.LoadedWhisperIcon
import com.android.systemui.agenticon.ui.model.WhisperBackground
import com.android.systemui.dagger.qualifiers.UiBackground
import com.android.systemui.display.dagger.DisplayAware
import com.android.systemui.display.dagger.PerDisplaySingleton
import com.android.systemui.graphics.ImageLoader
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.wallpaper.WallpaperColorsWrapper
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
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
    @DisplayAware private val context: Context,
) : ShortWhisperSceneViewModel {
    private val logger = Logger(logBuffer, tag = "WhisperVM")

    override val mainContent: EventMainContentModel?
        get() = interactor.mainContent

    override val background: UntrustedIconModel?
        get() = interactor.background

    override val contentDescription: CharSequence?
        get() = contentDescription()

    override val hasAttributionCallback: Boolean
        get() = interactor.attributionCallback != null

    override val hasClickAction: Boolean
        get() = interactor.clickAction != null

    override val currentTimeout: Duration
        get() = interactor.currentTimeout ?: AgentIconConfig.Whisper.Contextual.timeout

    override val appName: String?
        get() = interactor.appName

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

    override fun invokeAttributionCallback() {
        interactor.attributionCallback?.let {
            interactor.logLongPress()
            it.invoke()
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

                val primaryWallpaperColor = Color(wallpaperColors.primaryColor.toArgb())
                WhisperBackground.Custom(
                    backgroundDrawable = drawable,
                    textColor = contrastingTextColor,
                    primaryWallpaperColor = primaryWallpaperColor,
                )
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
    ): LoadedWhisperIcon? {
        return withContext(uiBackgroundCoroutineContext) {
            val drawable =
                icon.loadDrawable(
                    context = context,
                    imageLoader = imageLoader,
                    coroutineContext = uiBackgroundCoroutineContext,
                    dimensions = dimensions,
                    preferMonochromeIfAdaptive = false,
                    allocator = ImageDecoder.ALLOCATOR_SOFTWARE,
                )
            drawable?.let {
                LoadedWhisperIcon(drawable = it, isTintable = isSingleColorGrayscale(it))
            }
        }
    }

    /**
     * Returns true if the given drawable is completely grayscale of a single color and false
     * otherwise.
     */
    @WorkerThread
    private fun isSingleColorGrayscale(drawable: Drawable): Boolean {
        if (drawable is BitmapDrawable && drawable.bitmap.config?.equals(Config.ALPHA_8) == true) {
            // ALPHA_8 bitmaps only store translucency and no color, so they're single-color
            // grayscale by definition.
            return true
        }

        if (
            drawable is BitmapDrawable &&
                drawable.bitmap.width <= MAXIMUM_SMALL_BITMAP_SIZE &&
                drawable.bitmap.height <= MAXIMUM_SMALL_BITMAP_SIZE
        ) {
            if (drawable.bitmap.config?.equals(Config.HARDWARE) == true) {
                // We can't check pixels on hardware bitmaps, so just assume it's not single color
                // grayscale.
                return false
            }

            if (drawable.bitmap.isRecycled) {
                // We can't check pixels on recycled bitmaps, so just assume it's not single color
                // grayscale.
                return false
            }

            // For drawables that are already bitmaps and are already small enough, just analyze
            // them directly without copying.
            return drawable.bitmap.isSingleColorGrayscale()
        }

        // Otherwise, draw the drawable onto a bitmap and analyze it.
        val oldBounds = Rect(drawable.bounds)
        val bitmap = createBitmap(GRAYSCALE_CANVAS_SIZE, GRAYSCALE_CANVAS_SIZE)
        return try {
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, GRAYSCALE_CANVAS_SIZE, GRAYSCALE_CANVAS_SIZE)
            drawable.draw(canvas)
            bitmap.isSingleColorGrayscale()
        } catch (e: Exception) {
            logger.e({ "Exception when checking isSingleColorGrayscale" }, e) {}
            false
        } finally {
            drawable.bounds = oldBounds
            bitmap.recycle()
        }
    }

    private fun Bitmap.isSingleColorGrayscale(): Boolean {
        val pixels = IntArray(width * height)
        getPixels(pixels, 0, width, 0, 0, width, height)

        var baseColor: Int? = null
        for (pixel in pixels) {
            val alpha = (pixel ushr 24) and 0xFF
            // Skip transparent and nearly transparent edge pixels to avoid antialiasing artifacts
            if (alpha < ALPHA_TOLERANCE) {
                continue
            }

            val r = (pixel ushr 16) and 0xFF
            val g = (pixel ushr 8) and 0xFF
            val b = pixel and 0xFF

            // Check if the pixel color is grayscale (R, G, and B approximately equal)
            if (
                abs(r - g) > GRAYSCALE_TOLERANCE ||
                    abs(r - b) > GRAYSCALE_TOLERANCE ||
                    abs(g - b) > GRAYSCALE_TOLERANCE
            ) {
                return false
            }

            // Check if pixel matches all other pixels
            if (baseColor == null) {
                baseColor = pixel
            } else {
                val rDiff = abs(((baseColor ushr 16) and 0xFF) - r)
                val gDiff = abs(((baseColor ushr 8) and 0xFF) - g)
                val bDiff = abs((baseColor and 0xFF) - b)
                if (rDiff > COLOR_TOLERANCE || gDiff > COLOR_TOLERANCE || bDiff > COLOR_TOLERANCE) {
                    return false
                }
            }
        }
        return true
    }

    private fun contentDescription(): String? {
        val customDescription = interactor.contentDescription
        if (!customDescription.isNullOrEmpty()) {
            return customDescription.toString()
        }

        val mainContent = interactor.mainContent
        val appName = interactor.appName
        val text = mainContent?.text
        if (appName.isNullOrBlank()) {
            return if (!text.isNullOrEmpty()) text else null
        }

        return if (text.isNullOrEmpty()) {
            context.getString(R.string.whisper_icon_only_content_description, appName)
        } else {
            context.getString(R.string.whisper_text_content_description, appName, text)
        }
    }

    override fun dismiss(reason: WhisperDismissReason) {
        agentIconInteractor.dismissWhisper(reason = reason)
    }

    companion object {
        private const val ALPHA_TOLERANCE = 20
        private const val COLOR_TOLERANCE = 15
        private const val GRAYSCALE_TOLERANCE = 15
        private const val GRAYSCALE_CANVAS_SIZE = 32
        /**
         * The maximum size at which a bitmap is considered small enough that we can analyze the
         * bitmap color's directly without downscaling.
         */
        @VisibleForTesting const val MAXIMUM_SMALL_BITMAP_SIZE = 64
    }
}
