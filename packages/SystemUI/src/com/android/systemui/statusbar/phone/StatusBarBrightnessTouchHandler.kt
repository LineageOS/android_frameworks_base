/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.statusbar.phone

import android.database.ContentObserver
import android.hardware.display.DisplayManager
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.android.settingslib.display.BrightnessUtils
import com.android.systemui.Gefingerpoken
import com.android.systemui.brightness.domain.interactor.BrightnessPolicyEnforcementInteractor
import com.android.systemui.brightness.domain.interactor.ScreenBrightnessInteractor
import com.android.systemui.brightness.domain.model.GammaBrightness
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.shade.domain.interactor.PanelExpansionInteractor
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.util.policy.PolicyRestriction
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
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
 * Adjusts the brightness when dragging horizontally across the status bar. All other touches are
 * passed on to [delegate].
 */
class StatusBarBrightnessTouchHandler
@AssistedInject
constructor(
    @Assisted private val view: View,
    @Assisted private val delegate: Gefingerpoken,
    @Assisted private val onDragTouch: (MotionEvent) -> Unit,
    @Application private val scope: CoroutineScope,
    @Background private val bgDispatcher: CoroutineDispatcher,
    private val displayManager: DisplayManager,
    private val panelExpansionInteractor: PanelExpansionInteractor,
    private val screenBrightnessInteractor: ScreenBrightnessInteractor,
    private val brightnessPolicyEnforcementInteractor: BrightnessPolicyEnforcementInteractor,
    private val selectedUserInteractor: SelectedUserInteractor,
) : Gefingerpoken {

    private val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop

    @Volatile private var enabled = false
    private var settingJob: Job? = null

    private var canStartDrag = false
    private var pointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f

    /** Touch positions of the ongoing drag, null when not dragging. */
    private var dragPositions: Channel<Float>? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        settingJob?.cancel()
        settingJob =
            scope.launch(bgDispatcher) {
                selectedUserInteractor.selectedUser
                    .flatMapLatest { userId -> settingFlow(userId) }
                    .collect { enabled = it }
            }
    }

    fun stop() {
        settingJob?.cancel()
        settingJob = null
        enabled = false
        endDrag()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean =
        handleTouch(ev, delegate::onInterceptTouchEvent)

    override fun onTouchEvent(ev: MotionEvent): Boolean = handleTouch(ev, delegate::onTouchEvent)

    private fun handleTouch(ev: MotionEvent, forward: (MotionEvent) -> Boolean): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                endDrag()
                canStartDrag = enabled && panelExpansionInteractor.isFullyCollapsed
                pointerId = ev.getPointerId(0)
                downX = ev.x
                downY = ev.y
            }
            MotionEvent.ACTION_POINTER_DOWN -> canStartDrag = false
            MotionEvent.ACTION_MOVE ->
                if (canStartDrag && shouldStartDrag(ev)) {
                    startDrag(ev.x)
                    // The delegate has seen the start of this gesture and could still expand the
                    // shade.
                    val cancel = MotionEvent.obtain(ev)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    forward(cancel)
                    cancel.recycle()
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
        onDragTouch(ev)
        return true
    }

    private fun shouldStartDrag(ev: MotionEvent): Boolean {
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
        val width = view.width.coerceAtLeast(1)
        scope.launch(bgDispatcher) { adjustBrightness(positions, startX, width) }
    }

    private fun endDrag() {
        dragPositions?.close()
        dragPositions = null
    }

    private suspend fun adjustBrightness(
        positions: ReceiveChannel<Float>,
        startX: Float,
        width: Int,
    ) {
        val restriction = brightnessPolicyEnforcementInteractor.brightnessPolicyRestriction.first()
        if (restriction is PolicyRestriction.Restricted) return

        // ScreenBrightnessInteractor.gammaBrightness starts with a placeholder value when nothing
        // else is collecting it.
        val info = displayManager.getDisplay(view.context.displayId)?.brightnessInfo ?: return
        if (info.isBrightnessOverrideByWindow) return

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
        fun readSetting() =
            LineageSettings.System.getIntForUser(
                resolver,
                LineageSettings.System.STATUS_BAR_BRIGHTNESS_CONTROL,
                0,
                userId,
            ) != 0

        val observer =
            object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) {
                    trySend(readSetting())
                }
            }
        resolver.registerContentObserver(
            LineageSettings.System.getUriFor(LineageSettings.System.STATUS_BAR_BRIGHTNESS_CONTROL),
            /* notifyForDescendants = */ false,
            observer,
            userId,
        )
        trySend(readSetting())
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    @AssistedFactory
    interface Factory {
        fun create(
            view: View,
            delegate: Gefingerpoken,
            onDragTouch: (MotionEvent) -> Unit,
        ): StatusBarBrightnessTouchHandler
    }
}
