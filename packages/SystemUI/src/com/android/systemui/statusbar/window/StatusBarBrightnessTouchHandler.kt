/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.window

import android.database.ContentObserver
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.android.settingslib.display.BrightnessUtils
import com.android.systemui.brightness.domain.interactor.BrightnessPolicyEnforcementInteractor
import com.android.systemui.brightness.domain.interactor.ScreenBrightnessInteractor
import com.android.systemui.brightness.domain.model.GammaBrightness
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.statusbar.phone.AutoHideController
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.util.policy.PolicyRestriction
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import dagger.Lazy
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import lineageos.providers.LineageSettings

/**
 * Adjusts the brightness when dragging horizontally across the status bar. Sits at the window, so
 * it works with both the legacy and the scene container touch handling.
 */
class StatusBarBrightnessTouchHandler
@AssistedInject
constructor(
    @Assisted private val view: View,
    @Application private val scope: CoroutineScope,
    @Background private val bgDispatcher: CoroutineDispatcher,
    private val displayManager: DisplayManager,
    private val autoHideController: AutoHideController,
    private val selectedUserInteractor: SelectedUserInteractor,
    // Lazy to avoid a dependency cycle through ActivityStarter
    private val screenBrightnessInteractorLazy: Lazy<ScreenBrightnessInteractor>,
    private val brightnessPolicyInteractorLazy: Lazy<BrightnessPolicyEnforcementInteractor>,
) : View.OnAttachStateChangeListener {

    @Volatile private var enabled = false
    private var settingJob: Job? = null

    private var canStartDrag = false
    private var pointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f

    /** Touch positions of the ongoing drag, null when not dragging. */
    private var dragPositions: Channel<Float>? = null

    init {
        if (view.context.displayId == Display.DEFAULT_DISPLAY) {
            view.addOnAttachStateChangeListener(this)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onViewAttachedToWindow(v: View) {
        settingJob =
            scope.launch(bgDispatcher) {
                selectedUserInteractor.selectedUser.flatMapLatest(::settingFlow).collect {
                    enabled = it
                }
            }
    }

    override fun onViewDetachedFromWindow(v: View) {
        settingJob?.cancel()
        enabled = false
        endDrag()
    }

    fun dispatchTouchEvent(ev: MotionEvent, forward: (MotionEvent) -> Boolean): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                endDrag()
                canStartDrag = enabled && ev.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                pointerId = ev.getPointerId(0)
                downX = ev.x
                downY = ev.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> canStartDrag = false
            MotionEvent.ACTION_MOVE ->
                if (canStartDrag && shouldStartDrag(ev)) {
                    // The views have seen the start of this gesture and could still expand the
                    // shade.
                    val cancel = MotionEvent.obtain(ev)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    forward(cancel)
                    cancel.recycle()
                    startDrag(ev.x)
                }
        }

        val positions = dragPositions ?: return forward(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val index = ev.findPointerIndex(pointerId)
                if (index >= 0) {
                    positions.trySend(ev.getX(index))
                }
            }
            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> endDrag()
        }
        return true
    }

    private fun shouldStartDrag(ev: MotionEvent): Boolean {
        val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop
        val dx = abs(ev.x - downX)
        val dy = abs(ev.y - downY)
        if (dx > touchSlop && dx > 2 * dy) {
            return true
        }
        if (dy > touchSlop) {
            canStartDrag = false
        }
        return false
    }

    private fun startDrag(startX: Float) {
        canStartDrag = false
        val positions = Channel<Float>(Channel.CONFLATED)
        dragPositions = positions
        autoHideController.suspendAutoHide()
        val width = view.width.coerceAtLeast(1)
        scope.launch(bgDispatcher) { adjustBrightness(positions, startX, width) }
    }

    private fun endDrag() {
        val positions = dragPositions ?: return
        positions.close()
        dragPositions = null
        autoHideController.resumeSuspendedAutoHide()
    }

    private suspend fun adjustBrightness(
        positions: ReceiveChannel<Float>,
        startX: Float,
        width: Int,
    ) {
        val restriction = brightnessPolicyInteractorLazy.get().brightnessPolicyRestriction.first()
        if (restriction is PolicyRestriction.Restricted) return

        // ScreenBrightnessInteractor.gammaBrightness starts with a placeholder value when nothing
        // else is collecting it.
        val info = displayManager.getDisplay(view.context.displayId)?.brightnessInfo ?: return
        if (info.isBrightnessOverrideByWindow) return

        val screenBrightnessInteractor = screenBrightnessInteractorLazy.get()
        val min = screenBrightnessInteractor.minGammaBrightness.value.toFloat()
        val max = screenBrightnessInteractor.maxGammaBrightness.value.toFloat()
        var brightness =
            BrightnessUtils.convertLinearToGammaFloat(
                    info.brightness,
                    info.brightnessMinimum,
                    info.brightnessMaximum,
                )
                .toFloat()
        var lastX = startX
        for (x in positions) {
            brightness = (brightness + (x - lastX) / width * (max - min)).coerceIn(min, max)
            lastX = x
            screenBrightnessInteractor.setTemporaryBrightness(
                GammaBrightness(brightness.roundToInt())
            )
        }
        screenBrightnessInteractor.setBrightness(GammaBrightness(brightness.roundToInt()))
    }

    private fun settingFlow(userId: Int): Flow<Boolean> = conflatedCallbackFlow {
        val resolver = view.context.contentResolver
        val key = LineageSettings.System.STATUS_BAR_BRIGHTNESS_CONTROL
        val observer =
            object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) {
                    trySend(LineageSettings.System.getIntForUser(resolver, key, 0, userId) != 0)
                }
            }
        resolver.registerContentObserver(
            LineageSettings.System.getUriFor(key),
            /* notifyForDescendants = */ false,
            observer,
            userId,
        )
        observer.onChange(true)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    @AssistedFactory
    interface Factory {
        fun create(view: View): StatusBarBrightnessTouchHandler
    }
}
