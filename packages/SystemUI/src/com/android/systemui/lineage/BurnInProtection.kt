/*
 * SPDX-FileCopyrightText: Evolution X
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.systemui.lineage

import android.view.Display
import android.view.View
import com.android.systemui.doze.util.getBurnInOffset
import com.android.systemui.res.R

/** Periodically shifts [targets] by a few pixels while the view it listens to is attached. */
class BurnInProtection(private vararg val targets: View) : View.OnAttachStateChangeListener {

    private var ticker: Runnable? = null

    override fun onViewAttachedToWindow(v: View) {
        if (v.display?.displayId != Display.DEFAULT_DISPLAY) return

        val maxX = v.resources.getDimensionPixelSize(R.dimen.system_bar_burn_in_max_offset_x)
        val maxY = v.resources.getDimensionPixelSize(R.dimen.system_bar_burn_in_max_offset_y)
        ticker =
            object : Runnable {
                    override fun run() {
                        if (v.display?.state == Display.STATE_ON) {
                            shiftTargets(
                                getBurnInOffset(2 * maxX, xAxis = true) - maxX,
                                getBurnInOffset(2 * maxY, xAxis = false) - maxY,
                            )
                        }
                        v.postDelayed(this, SHIFT_INTERVAL_MS)
                    }
                }
                .also { it.run() }
    }

    override fun onViewDetachedFromWindow(v: View) {
        ticker?.let { v.removeCallbacks(it) }
        ticker = null
    }

    private fun shiftTargets(x: Int, y: Int) {
        targets.forEach {
            it.translationX = x.toFloat()
            it.translationY = y.toFloat()
        }
    }

    private companion object {
        const val SHIFT_INTERVAL_MS = 60_000L
    }
}
