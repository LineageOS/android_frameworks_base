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
 * limitations under the License
 */

package com.android.systemui.scene.ui.view

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.util.Pair
import android.view.DisplayCutout
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import androidx.core.view.updateMargins
import com.android.systemui.Flags
import com.android.systemui.compose.ComposeInitializer
import com.android.systemui.res.R
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** A view that can serve as the root of the main SysUI window. */
open class WindowRootView(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {

    private lateinit var layoutInsetsController: LayoutInsetsController
    private var leftInset = 0
    private var rightInset = 0

    private var previousInsets: WindowInsets? = null
    private lateinit var windowRootViewKeyEventHandler: WindowRootViewKeyEventHandler

    protected open val composeCoroutineContext: CoroutineContext = EmptyCoroutineContext

    fun setWindowRootViewKeyEventHandler(wrvkeh: WindowRootViewKeyEventHandler) {
        windowRootViewKeyEventHandler = wrvkeh
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()

        if (isRoot()) {
            ComposeInitializer.onAttachedToWindow(
                this,
                useSeparateThreadUnsafe = false,
                coroutineContext = composeCoroutineContext,
            )
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()

        if (isRoot()) {
            ComposeInitializer.onDetachedFromWindow(this)
        }
    }

    override fun generateLayoutParams(attrs: AttributeSet?): FrameLayout.LayoutParams? {
        return LayoutParams(context, attrs)
    }

    override fun generateDefaultLayoutParams(): FrameLayout.LayoutParams? {
        return LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
        )
    }

    override fun onApplyWindowInsets(windowInsets: WindowInsets): WindowInsets? {
        if (windowInsets == previousInsets) {
            return windowInsets
        }
        val insets = windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        if (fitsSystemWindows) {
            val paddingChanged = insets.top != paddingTop || insets.bottom != paddingBottom

            // Drop top inset, and pass through bottom inset.
            if (paddingChanged) {
                setPadding(0, 0, 0, 0)
            }
        } else {
            val changed =
                paddingLeft != 0 || paddingRight != 0 || paddingTop != 0 || paddingBottom != 0
            if (changed) {
                setPadding(0, 0, 0, 0)
            }
        }
        leftInset = 0
        rightInset = 0

        val displayCutout = rootWindowInsets.displayCutout
        val pairInsets: Pair<Int, Int> =
            layoutInsetsController.getinsets(windowInsets, displayCutout)
        leftInset = pairInsets.first
        rightInset = pairInsets.second
        applyMargins()
        return windowInsets.also { previousInsets = WindowInsets(it) }
    }

    fun setLayoutInsetsController(layoutInsetsController: LayoutInsetsController) {
        this.layoutInsetsController = layoutInsetsController
    }

    private fun applyMargins() {
        val count = childCount
        var hasChildMarginUpdated = false
        for (i in 0 until count) {
            val child = getChildAt(i)
            if (child.layoutParams is LayoutParams) {
                val layoutParams = child.layoutParams as LayoutParams
                if (
                    !layoutParams.ignoreRightInset &&
                        (layoutParams.rightMargin != rightInset ||
                            layoutParams.leftMargin != leftInset)
                ) {
                    layoutParams.updateMargins(left = leftInset, right = rightInset)
                    hasChildMarginUpdated = true
                }
            }
        }
        if (hasChildMarginUpdated) {
            // Request layout at once after all children's margins has updated
            requestLayout()
        }
    }

    /**
     * Returns `true` if this view is the true root of the view-hierarchy; `false` otherwise.
     *
     * Please see the class-level documentation to understand why this is possible.
     */
    private fun isRoot(): Boolean {
        // TODO(b/283300105): remove this check once there's only one subclass of WindowRootView.
        return parent.let { it !is View || it.id == android.R.id.content }
    }

    /**
     * A guard flag to distinguish between automatic framework-initiated focus requests (e.g. on
     * screen lock, wake up, or window focus change in non-touch mode) and intentional
     * user-initiated keyboard navigation requests.
     *
     * By default, this flag is `false`, which blocks the framework from automatically focusing the
     * first available view. When an active key event (like a Tab key press) is processed, the flag
     * is temporarily set to `true` in [dispatchKeyEvent] to permit focus restoration, and is reset
     * to `false` asynchronously afterwards.
     */
    private var allowFocusRestoration = false
    private var resetFocusRestorationRunnable: Runnable? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (Flags.blockAutomaticKeyguardAutofocus()) {
            allowFocusRestoration = true
            if (resetFocusRestorationRunnable == null) {
                resetFocusRestorationRunnable = Runnable { allowFocusRestoration = false }
            }
            // Reset the flag asynchronously on the next message loop iteration by calling [post].
            // This ensures the flag remains true during any synchronous focus navigation
            // (restoreDefaultFocus) triggered by this event in ViewRootImpl after this method
            // returns.
            post(resetFocusRestorationRunnable)
        }
        windowRootViewKeyEventHandler.collectKeyEvent(event)

        if (windowRootViewKeyEventHandler.interceptMediaKey(event)) {
            return true
        }

        if (super.dispatchKeyEvent(event)) {
            return true
        }

        return windowRootViewKeyEventHandler.dispatchKeyEvent(event)
    }

    override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
        return windowRootViewKeyEventHandler.dispatchKeyEventPreIme(event) ?: false
    }

    override fun restoreDefaultFocus(): Boolean {
        if (Flags.blockAutomaticKeyguardAutofocus() && !isInTouchMode && !allowFocusRestoration) {
            return false
        }
        return super.restoreDefaultFocus()
    }

    override fun requestFocus(direction: Int, previouslyFocusedRect: Rect?): Boolean {
        if (Flags.blockAutomaticKeyguardAutofocus() && !isInTouchMode && !allowFocusRestoration) {
            return false
        }
        return super.requestFocus(direction, previouslyFocusedRect)
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        // Reset the token when the window loses focus (e.g., locking the screen,
        // screen going black, or unlocking to launcher). This ensures that any
        // unconsumed key events do not stale-leak and inadvertently enable
        // autofocus during the next lockscreen session.
        if (Flags.blockAutomaticKeyguardAutofocus() && !hasWindowFocus) {
            allowFocusRestoration = false
        }
    }

    override fun focusableViewAvailable(v: View?) {
        if (Flags.blockAutomaticKeyguardAutofocus() && !isInTouchMode && !allowFocusRestoration) {
            // Do not propagate focusableViewAvailable to parent to prevent the framework from
            // automatically focusing the first available view when lockscreen elements or
            // notifications become visible in non-touch mode.
            return
        }
        super.focusableViewAvailable(v)
    }

    /** Controller responsible for calculating insets for the shade window. */
    interface LayoutInsetsController {

        /** Update the insets and calculate them accordingly. */
        fun getinsets(windowInsets: WindowInsets?, displayCutout: DisplayCutout?): Pair<Int, Int>
    }

    private class LayoutParams : FrameLayout.LayoutParams {
        var ignoreRightInset = false

        constructor(width: Int, height: Int) : super(width, height)

        @SuppressLint("CustomViewStyleable")
        constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
            val obtainedAttributes =
                context.obtainStyledAttributes(attrs, R.styleable.StatusBarWindowView_Layout)
            ignoreRightInset =
                obtainedAttributes.getBoolean(
                    R.styleable.StatusBarWindowView_Layout_ignoreRightInset,
                    false,
                )
            obtainedAttributes.recycle()
        }
    }
}
