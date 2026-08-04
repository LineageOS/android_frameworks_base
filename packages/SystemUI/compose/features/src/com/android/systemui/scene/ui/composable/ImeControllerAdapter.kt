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

package com.android.systemui.scene.ui.composable

import android.graphics.Insets
import android.os.CancellationSignal
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimationControlListener
import android.view.WindowInsetsAnimationController
import com.android.systemui.scene.ui.composable.ImeControllerAdapter.ImeControlListener

/** Abstraction for controlling IME window insets during animated transitions, for testing. */
interface ImeControllerAdapter {

    /** Whether the underlying platform controller is ready to receive inset updates. */
    val isReady: Boolean

    /** The window insets when the IME is fully hidden. */
    val hiddenStateInsets: Insets

    /** The window insets when the IME is fully shown. */
    val shownStateInsets: Insets

    /** Listener interface for receiving window insets animation control lifecycle events. */
    interface ImeControlListener {
        /** Called when the insets controller is ready to animate. */
        fun onReady(adapter: ImeControllerAdapter)

        /** Called when the insets animation finishes naturally. */
        fun onFinished()

        /** Called when the insets animation is cancelled by the system or caller. */
        fun onCancelled()
    }

    /** Requests window insets animation control from the system. */
    fun requestControl(listener: ImeControlListener)

    /** Applies animated insets, alpha, and visibility fraction to the IME window. */
    fun setInsetsAndAlpha(insets: Insets, alpha: Float, fraction: Float)

    /** Finishes the insets animation, leaving the IME in the requested [showIme] state. */
    fun finish(showIme: Boolean)

    /** Cancels the insets animation control request. */
    fun cancel()
}

/**
 * Android platform implementation of [ImeControllerAdapter] using
 * [WindowInsetsAnimationController].
 */
internal class AndroidWindowInsetsControllerAdapter(private val viewProvider: () -> View?) :
    ImeControllerAdapter {

    // Requesting control of the animation is asynchronous, so wrap it in a session to properly
    // handle a new request coming in while waiting for the old one.
    private var currentSession: ImeControlSession? = null

    override val isReady: Boolean
        get() = currentSession?.isReady == true

    override val hiddenStateInsets: Insets
        get() = currentSession?.hiddenStateInsets ?: Insets.NONE

    override val shownStateInsets: Insets
        get() = currentSession?.shownStateInsets ?: Insets.NONE

    override fun requestControl(listener: ImeControlListener) {
        // Cancel current session before re-requesting control
        cancel()

        val insetsController = viewProvider()?.windowInsetsController
        if (insetsController == null) {
            listener.onCancelled()
            return
        }

        val session = ImeControlSession(adapter = this, listener = listener)
        currentSession = session

        insetsController.controlWindowInsetsAnimation(
            WindowInsets.Type.ime(),
            /* durationMillis = */ -1L,
            /* interpolator = */ null,
            session.cancellationSignal,
            session,
        )
    }

    override fun setInsetsAndAlpha(insets: Insets, alpha: Float, fraction: Float) {
        currentSession?.setInsetsAndAlpha(insets, alpha, fraction)
    }

    override fun finish(showIme: Boolean) {
        currentSession?.finish(showIme)
        currentSession = null
    }

    override fun cancel() {
        currentSession?.cancel()
        currentSession = null
    }
}

/**
 * Encapsulates an active [WindowInsetsAnimationController] session and bridges platform lifecycle
 * callbacks ([WindowInsetsAnimationControlListener]) to [ImeControllerAdapter.ImeControlListener].
 */
private class ImeControlSession(
    private val adapter: AndroidWindowInsetsControllerAdapter,
    private val listener: ImeControlListener,
) : WindowInsetsAnimationControlListener {

    val cancellationSignal = CancellationSignal()
    private var activeController: WindowInsetsAnimationController? = null
    var isDisposed: Boolean = false
        private set

    val isReady: Boolean
        get() = !isDisposed && activeController?.isReady == true

    val hiddenStateInsets: Insets
        get() = activeController?.hiddenStateInsets ?: Insets.NONE

    val shownStateInsets: Insets
        get() = activeController?.shownStateInsets ?: Insets.NONE

    fun setInsetsAndAlpha(insets: Insets, alpha: Float, fraction: Float) {
        val controller = activeController ?: return
        if (!isDisposed && controller.isUsable) {
            controller.setInsetsAndAlpha(insets, alpha, fraction)
        }
    }

    fun finish(showIme: Boolean) {
        if (isDisposed) return
        isDisposed = true
        val controller = activeController
        if (controller?.isUsable == true) {
            controller.finish(showIme)
        } else {
            cancellationSignal.cancel()
        }
    }

    fun cancel() {
        if (isDisposed) return
        isDisposed = true
        cancellationSignal.cancel()
    }

    override fun onReady(controller: WindowInsetsAnimationController, types: Int) {
        if (isDisposed) return
        this.activeController = controller
        listener.onReady(adapter)
    }

    private fun onSessionEnded(isCancelled: Boolean) {
        if (isDisposed) return
        isDisposed = true
        if (isCancelled) {
            listener.onCancelled()
        } else {
            listener.onFinished()
        }
    }

    override fun onFinished(controller: WindowInsetsAnimationController) {
        onSessionEnded(isCancelled = false)
    }

    override fun onCancelled(controller: WindowInsetsAnimationController?) {
        onSessionEnded(isCancelled = true)
    }
}

/** Returns true if the controller is ready and has not been cancelled by the system. */
private val WindowInsetsAnimationController.isUsable: Boolean
    get() = isReady && !isCancelled
