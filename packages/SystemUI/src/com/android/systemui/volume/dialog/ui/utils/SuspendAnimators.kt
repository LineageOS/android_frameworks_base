/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.volume.dialog.ui.utils

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.animation.ValueAnimator.AnimatorUpdateListener
import android.view.ViewPropertyAnimator
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import com.airbnb.lottie.LottieDrawable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.DisposableHandle

/**
 * Starts animation and suspends until it's finished. Cancels the animation if the running coroutine
 * is canceled.
 *
 * Careful! This method overrides [ViewPropertyAnimator.setListener].
 */
suspend fun ViewPropertyAnimator.suspendAnimate() = runUntilCompleted { complete ->
    start()
    setListener(CompleteAnimationListener(complete))
    DisposableHandle {
        setListener(null)
        cancel()
    }
}

/**
 * Starts animation and suspends until it's finished. Cancels the animation if the running coroutine
 * is cancelled.
 */
@Suppress("UNCHECKED_CAST")
suspend fun <T> ValueAnimator.suspendAnimate(onValueChanged: (T) -> Unit) =
    runUntilCompleted { complete ->
        val listener = CompleteAnimationListener(complete)
        addListener(listener)
        val updateListener = AnimatorUpdateListener { onValueChanged(it.animatedValue as T) }
        addUpdateListener(updateListener)
        start()
        DisposableHandle {
            removeUpdateListener(updateListener)
            removeListener(listener)
            cancel()
        }
    }

/**
 * Starts spring animation and suspends until it's finished. Cancels the animation if the running
 * coroutine is cancelled.
 */
suspend fun SpringAnimation.suspendAnimate(
    finalPosition: Float = 1f,
    onAnimationUpdate: (Float) -> Unit = {},
) = runUntilCompleted { complete ->
    val updateListener =
        DynamicAnimation.OnAnimationUpdateListener { _, value, _ -> onAnimationUpdate(value) }
    val endListener = DynamicAnimation.OnAnimationEndListener { _, _, _, _ -> complete() }
    addUpdateListener(updateListener)
    addEndListener(endListener)
    animateToFinalPosition(finalPosition)
    DisposableHandle {
        removeUpdateListener(updateListener)
        removeEndListener(endListener)
        cancel()
    }
}

/**
 * Starts the animation and suspends until it's finished. Cancels the animation if the running
 * coroutine is canceled.
 */
suspend fun LottieDrawable.suspendAnimate() = runUntilCompleted { complete ->
    val listener = CompleteAnimationListener(complete)
    addAnimatorListener(listener)
    start()
    DisposableHandle {
        removeAnimatorListener(listener)
        stop()
    }
}

private class CompleteAnimationListener(private val complete: () -> Unit) :
    AnimatorListenerAdapter() {
    override fun onAnimationEnd(animation: Animator) {
        complete()
    }

    override fun onAnimationCancel(animation: Animator) {
        complete()
    }
}

/**
 * Runs [action] and suspends until either canceled or complete is called. Called may use
 * [DisposableHandle.dispose] to free the resources occupied during the [action]
 */
private suspend fun runUntilCompleted(action: (complete: () -> Unit) -> DisposableHandle) {
    val complete = CompletableDeferred<Unit>()
    var handle: DisposableHandle? = null
    try {
        handle = action { complete.complete(Unit) }
        complete.await()
    } finally {
        handle?.dispose()
    }
}
