/*
 * Copyright (C) 2021 The Android Open Source Project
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
package com.android.keyguard

import android.hardware.display.DisplayManager
import android.text.TextUtils
import android.view.Display
import android.view.View
import com.android.systemui.util.ViewController
import javax.inject.Inject

/** Controller for [CarrierText]. */
class CarrierTextController
@Inject
constructor(view: CarrierText, carrierTextManagerBuilder: CarrierTextManager.Builder) :
    ViewController<CarrierText>(view) {

    private val carrierTextManager: CarrierTextManager =
        carrierTextManagerBuilder
            .setShowAirplaneMode(mView.showAirplaneMode)
            .setShowMissingSim(mView.showMissingSim)
            .setDebugLocationString(mView.debugLocation)
            .build()

    private var visibility = View.GONE

    private val carrierTextCallback: CarrierTextManager.CarrierTextCallback =
        object : CarrierTextManager.CarrierTextCallback {
            override fun updateCarrierInfo(info: CarrierTextManager.CarrierTextCallbackInfo) {
                mView.text = info.carrierText
            }
        }

    private val displayManager: DisplayManager? =
        mView.context.getSystemService(DisplayManager::class.java)

    private val displayListener: DisplayManager.DisplayListener =
        object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}

            override fun onDisplayRemoved(displayId: Int) {}

            override fun onDisplayChanged(displayId: Int) {
                val display = mView.display
                if (display != null && display.displayId == displayId) {
                    updateEllipsize()
                }
            }
        }
    private val visibilityListener = CarrierText.OnVisibilityChangedListener { visibility: Int ->
        this.onVisibilityChanged(visibility)
    }

    public override fun onViewAttached() {
        carrierTextManager.setListening(carrierTextCallback)
        displayManager?.registerDisplayListener(displayListener, null)
        mView.setOnVisibilityChangedListener(visibilityListener)
        mView.setSelected(true)
        visibility = mView.visibility
        updateEllipsize()
    }

    public override fun onViewDetached() {
        carrierTextManager.setListening(null)
        displayManager?.unregisterDisplayListener(displayListener)
        mView.setOnVisibilityChangedListener(null)
        mView.setSelected(false)
    }

    private fun onVisibilityChanged(visibility: Int) {
        if (this.visibility == visibility) {
            return
        }

        this.visibility = visibility
        updateEllipsize()
    }

    private fun updateEllipsize() {
        val display = mView.display
        val isDisplayOn =
            display != null &&
                (display.state == Display.STATE_ON || display.committedState == Display.STATE_ON)
        mView.ellipsize =
            if (visibility == View.VISIBLE && isDisplayOn) {
                TextUtils.TruncateAt.MARQUEE
            } else {
                TextUtils.TruncateAt.END
            }
    }
}
