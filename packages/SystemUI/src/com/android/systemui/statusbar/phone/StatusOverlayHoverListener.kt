/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.systemui.statusbar.phone

import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.drawable.PaintDrawable
import android.view.MotionEvent
import android.view.View
import android.view.View.OnHoverListener
import androidx.annotation.ColorInt
import androidx.lifecycle.Lifecycle
import com.android.app.displaylib.PerDisplayRepository
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.display.dagger.SystemUIDisplaySubcomponent
import com.android.systemui.lifecycle.repeatWhenAttached
import com.android.systemui.plugins.DarkIconDispatcher
import com.android.systemui.res.R
import com.android.systemui.statusbar.data.repository.StatusBarConfigurationController
import com.android.systemui.statusbar.phone.SysuiDarkIconDispatcher.DarkChange
import com.android.systemui.statusbar.policy.ConfigurationController
import com.android.systemui.statusbar.policy.ConfigurationController.ConfigurationListener
import com.android.systemui.utils.lifecycle.repeatOnLifecycle
import com.android.systemui.utils.lifecycle.sysuiLifecycleScope
import javax.inject.Inject
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

class StatusOverlayHoverListenerFactory
@Inject
constructor(
    @Main private val resources: Resources,
    private val configurationController: ConfigurationController,
    private val displaySubcomponentRepository: PerDisplayRepository<SystemUIDisplaySubcomponent>,
) {

    /** Creates listener always using the same light color for overlay */
    fun createListener(view: View): StatusOverlayHoverListener =
        StatusOverlayHoverListener(
            view,
            configurationController,
            resources,
            flowOf(HoverTheme.LIGHT),
        )

    /**
     * Creates listener using [DarkIconDispatcher] to determine light or dark color of the overlay
     */
    fun createDarkAwareListener(
        view: View,
        customHeightPx: Int? = null,
    ): StatusOverlayHoverListener? {
        val darkIconDispatcher = view.darkIconDispatcher ?: return null
        return createDarkAwareListener(view, darkIconDispatcher.darkChangeFlow(), customHeightPx)
    }

    /**
     * Creates listener using provided [DarkChange] producer to determine light or dark color of the
     * overlay
     */
    @JvmOverloads
    fun createDarkAwareListener(
        view: View,
        darkFlow: StateFlow<DarkChange>,
        customHeightPx: Int? = null,
    ): StatusOverlayHoverListener? {
        val configurationController = view.statusBarConfigurationController ?: return null
        return StatusOverlayHoverListener(
            view,
            configurationController,
            view.resources,
            darkFlow.map { toHoverTheme(view, it) },
            customHeightPx,
        )
    }

    private val View.statusBarConfigurationController: StatusBarConfigurationController?
        get() = displaySubcomponentRepository[context.displayId]?.statusBarConfigurationController

    private val View.darkIconDispatcher: SysuiDarkIconDispatcher?
        get() = displaySubcomponentRepository[context.displayId]?.sysuiDarkIconDispatcher

    private fun toHoverTheme(view: View, darkChange: DarkChange): HoverTheme {
        val calculatedTint = DarkIconDispatcher.getTint(darkChange.areas, view, darkChange.tint)
        // currently calculated tint is either white or some shade of black.
        // So checking for Color.WHITE is deterministic compared to checking for Color.BLACK.
        // In the future checking Color.luminance() might be more appropriate.
        return if (calculatedTint == Color.WHITE) HoverTheme.LIGHT else HoverTheme.DARK
    }
}

/**
 * theme of hover drawable - it's different from device theme. This theme depends on view's
 * background and/or dark value returned from [DarkIconDispatcher]
 */
enum class HoverTheme {
    LIGHT,
    DARK,
}

/**
 * [OnHoverListener] that adds [Drawable] overlay on top of the status icons when cursor/stylus
 * starts hovering over them and removes overlay when status icons are no longer hovered
 */
class StatusOverlayHoverListener(
    private val view: View,
    private val configurationController: ConfigurationController,
    private val resources: Resources,
    private val themeFlow: Flow<HoverTheme>,
    private val customHeightPx: Int? = null,
) : OnHoverListener {

    @ColorInt private var darkColor: Int = 0
    @ColorInt private var lightColor: Int = 0
    private var cornerRadius = 0f
    private var lastTheme = HoverTheme.LIGHT

    val backgroundColor
        get() = if (lastTheme == HoverTheme.LIGHT) lightColor else darkColor

    /**
     * Starts the listener, returning a [DisposableHandle] that *must* be disposed of when the
     * listener should stop and release resources. Failing to dispose the handle will cause a memory
     * leak.
     */
    fun start(): DisposableHandle {
        return view
            .repeatWhenAttached {
                sysuiLifecycleScope.launch {
                    val configurationListener =
                        object : ConfigurationListener {
                            override fun onConfigChanged(newConfig: Configuration?) {
                                updateResources()
                            }
                        }
                    repeatOnLifecycle(Lifecycle.State.CREATED) {
                        configurationController.addCallback(configurationListener)
                    }
                    configurationController.removeCallback(configurationListener)
                }

                sysuiLifecycleScope.launch { themeFlow.collect { lastTheme = it } }
            }
            .also { updateResources() }
    }

    override fun onHover(v: View, event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_HOVER_ENTER) {
            val verticalMarginPx =
                if (customHeightPx == null) {
                    0
                } else if (customHeightPx >= v.height || customHeightPx <= 0) {
                    0
                } else {
                    (v.height - customHeightPx) / 2
                }
            val drawable =
                PaintDrawable(backgroundColor).apply {
                    setCornerRadius(cornerRadius)
                    setBounds(
                        /*left = */ 0,
                        /*top = */ verticalMarginPx,
                        /*right = */ v.width,
                        /*bottom = */ v.height - verticalMarginPx,
                    )
                }
            v.overlay.add(drawable)
        } else if (event.action == MotionEvent.ACTION_HOVER_EXIT) {
            v.overlay.clear()
        }
        return true
    }

    private fun updateResources() {
        lightColor = resources.getColor(R.color.status_bar_icons_hover_color_light)
        darkColor = resources.getColor(R.color.status_bar_icons_hover_color_dark)
        cornerRadius = resources.getDimension(R.dimen.status_icons_hover_state_background_radius)
    }
}
