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
package com.android.wm.shell.windowdecor.viewholder

import android.app.ActivityManager.RunningTaskInfo
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.widget.ImageButton
import androidx.annotation.DimenRes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.toArgb
import com.android.window.flags.Flags
import com.android.wm.shell.R
import com.android.wm.shell.windowdecor.WindowDecorLinearLayout
import com.android.wm.shell.windowdecor.WindowDecorationActions
import com.android.wm.shell.windowdecor.common.DecorThemeUtil
import com.android.wm.shell.windowdecor.common.DrawableInsets
import com.android.wm.shell.windowdecor.common.OPACITY_100
import com.android.wm.shell.windowdecor.common.OPACITY_55
import com.android.wm.shell.windowdecor.common.OPACITY_65
import com.android.wm.shell.windowdecor.common.Theme
import com.android.wm.shell.windowdecor.common.createBackgroundDrawable
import com.android.wm.shell.windowdecor.extension.isTransparentCaptionBarAppearance
import com.android.wm.shell.windowdecor.extension.throttleFirstClicks
import com.android.wm.shell.windowdecor.viewholder.AppPinnedViewHolder.AppPinnedData

/**
 * ViewHolder for the Pinned Controller, used for exclusive floating windows. Handles mostly theming
 * and listener plumbing.
 */
class AppPinnedViewHolder(
    override val rootView: View,
    private val windowDecorationActions: WindowDecorationActions,
    gestureInterceptor: WindowDecorLinearLayout.GestureInterceptor,
    onTouchListener: View.OnTouchListener? = null,
    onGenericMotionEventListener: View.OnGenericMotionListener? = null,
    decorThemeUtilFactory: DecorThemeUtil.Factory,
) : WindowDecorationViewHolder<AppPinnedData>() {

    data class AppPinnedData(val taskInfo: RunningTaskInfo, val hasGlobalFocus: Boolean) : Data()

    private val captionView: WindowDecorLinearLayout = rootView.requireViewById(R.id.pinned_caption)
    private val captionHandle: View = rootView.requireViewById(R.id.caption_handle)
    private val settingsButton = rootView.requireViewById<ImageButton>(R.id.settings_button)
    private val closeButton = rootView.requireViewById<ImageButton>(R.id.close_window)
    private val decorThemeUtil = decorThemeUtilFactory.create(rootView.context)

    private val darkColors = dynamicDarkColorScheme(rootView.context)
    private val lightColors = dynamicLightColorScheme(rootView.context)

    private lateinit var taskInfo: RunningTaskInfo

    init {
        if (Flags.useGestureInterceptorForPinnedWindows()) {
            captionView.setGestureInterceptor(gestureInterceptor)
            val onTouch =
                View.OnTouchListener { _, event ->
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        windowDecorationActions.onCaptionViewReceivedInteraction(taskInfo)
                    }
                    return@OnTouchListener false
                }
            settingsButton.setOnTouchListener(onTouch)
            closeButton.setOnTouchListener(onTouch)
        } else {
            captionView.setOnTouchListener(onTouchListener)
            captionView.setOnGenericMotionListener(onGenericMotionEventListener)
            captionHandle.setOnTouchListener(onTouchListener)
        }

        if (Flags.useGestureInterceptorForPinnedWindows()) {
            settingsButton.throttleFirstClicks(CLICK_DELAY) {
                getSettingsIntent()?.let {
                    windowDecorationActions.onOpenIntent(taskInfo.taskId, it)
                }
            }
            closeButton.throttleFirstClicks(CLICK_DELAY) {
                windowDecorationActions.onClose(taskInfo)
            }
        } else {
            settingsButton.setOnClickListener {
                getSettingsIntent()?.let {
                    windowDecorationActions.onOpenIntent(taskInfo.taskId, it)
                }
            }
            closeButton.setOnClickListener { windowDecorationActions.onClose(taskInfo) }
        }
    }

    override fun bindData(data: AppPinnedData) {
        taskInfo = data.taskInfo
        // by default pinned windows are always dark, unless the app explicitly sets a transparent
        // caption bar, in which case we use the best color scheme based on the background color's
        // luminance.
        val isTransparentCaptionBar = data.taskInfo.isTransparentCaptionBarAppearance
        val theme =
            when {
                isTransparentCaptionBar -> decorThemeUtil.getAppTheme(data.taskInfo)
                else -> Theme.DARK
            }
        val isThemeDark = theme == Theme.DARK
        val colorScheme = decorThemeUtil.getColorScheme(/* isDarkMode= */ isThemeDark)

        val backgroundColor =
            when {
                isTransparentCaptionBar -> Color.TRANSPARENT
                else -> colorScheme.surfaceContainerHigh.toArgb()
            }
        captionView.setBackgroundColor(backgroundColor)

        val foregroundColor = colorScheme.onSurface.toArgb()
        val opacity =
            when {
                isThemeDark && !data.hasGlobalFocus -> OPACITY_55
                !isThemeDark && !data.hasGlobalFocus -> OPACITY_65
                else -> OPACITY_100
            }
        val colorStateList = ColorStateList.valueOf(foregroundColor).withAlpha(opacity)

        closeButton.apply {
            imageTintList = colorStateList
            background =
                createBackgroundDrawable(
                    color = foregroundColor,
                    cornerRadius =
                        getDimensionPixelSize(
                            R.dimen.desktop_mode_pinned_header_button_corner_radius
                        ),
                    drawableInsets =
                        getDrawableInsets(R.dimen.desktop_mode_pinned_header_button_inset),
                )
        }

        settingsButton.apply {
            imageTintList = colorStateList
            background =
                createBackgroundDrawable(
                    color = foregroundColor,
                    cornerRadius =
                        getDimensionPixelSize(
                            R.dimen.desktop_mode_pinned_header_button_corner_radius
                        ),
                    drawableInsets =
                        getDrawableInsets(R.dimen.desktop_mode_pinned_header_button_inset),
                )
        }
    }

    fun setAppName(name: CharSequence) {
        closeButton.contentDescription =
            rootView.context.getString(R.string.close_button_text, name)
    }

    private fun getDrawableInsets(@DimenRes res: Int) =
        DrawableInsets(
            vertical = getDimensionPixelSize(res),
            horizontal = getDimensionPixelSize(res),
        )

    private fun getDimensionPixelSize(@DimenRes res: Int) =
        rootView.context.resources.getDimensionPixelSize(res)

    override fun setTaskFocusState(taskFocusState: Boolean) {
        captionView.setTaskFocusState(taskFocusState)
    }

    override fun onHandleMenuOpened() = Unit

    override fun onHandleMenuClosed() = Unit

    override fun close() {}

    private fun getSettingsIntent(): Intent? {
        val packageName = taskInfo.baseActivity?.packageName
        if (packageName == null) {
            Log.e(TAG, "Unable to find package name for the current window!")
            return null
        }
        return Intent(Settings.ACTION_PICTURE_IN_PICTURE_SETTINGS)
            .setData(Uri.fromParts("package", packageName, null))
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private companion object {
        const val TAG = "AppPinnedViewHolder"
        const val CLICK_DELAY = 500L
    }
}
