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
 * limitations under the License
 */

package com.android.systemui.statusbar.notification.shared

import android.view.View
import android.view.ViewGroup
import com.android.systemui.shared.system.BlurUtils.isLockscreenBlurForNotificationsEnabled
import java.util.function.Consumer

/** An interface that gets a callback when the parent alpha changes. */
interface ParentAlphaListener {
    fun onParentAlphaChanged(alpha: Float)
}

/**
 * A class that manages parent alpha and self alpha, so that it can pass down the alpha changes to
 * any child view that implements [ParentAlphaListener].
 */
class AlphaPropagationHelper(private val propagateAlpha: (Float) -> Unit) {
    private var parentAlpha: Float = 1.0f
    private var selfAlpha: Float = 1.0f

    constructor(consumer: Consumer<Float>) : this(consumer::accept)

    constructor(
        viewGroup: ViewGroup
    ) : this({ combinedAlpha: Float ->
        if (isLockscreenBlurForNotificationsEnabled()) {
            for (i in 0 until viewGroup.childCount) {
                val child = viewGroup.getChildAt(i)
                if (child is ParentAlphaListener) {
                    child.onParentAlphaChanged(combinedAlpha)
                }
            }
        }
    }) {
        if (isLockscreenBlurForNotificationsEnabled()) {
            viewGroup.setOnHierarchyChangeListener(
                object : ViewGroup.OnHierarchyChangeListener {
                    override fun onChildViewAdded(parent: View, child: View) {
                        if (child is ParentAlphaListener) {
                            child.onParentAlphaChanged(parentAlpha * selfAlpha)
                        }
                    }

                    override fun onChildViewRemoved(parent: View, child: View) {
                        if (child is ParentAlphaListener) {
                            child.onParentAlphaChanged(1.0f)
                        }
                    }
                }
            )
        }
    }

    fun setParentAlpha(alpha: Float) {
        if (!isLockscreenBlurForNotificationsEnabled()) return
        val clampedAlpha = alpha.coerceIn(0.0f, 1.0f)
        if (parentAlpha == clampedAlpha) return
        parentAlpha = clampedAlpha
        propagateAlpha(parentAlpha * selfAlpha)
    }

    fun setSelfAlpha(alpha: Float) {
        if (!isLockscreenBlurForNotificationsEnabled()) return
        val clampedAlpha = alpha.coerceIn(0.0f, 1.0f)
        if (selfAlpha == clampedAlpha) return
        selfAlpha = clampedAlpha
        propagateAlpha(parentAlpha * selfAlpha)
    }
}
