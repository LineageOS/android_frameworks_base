/*
 * Copyright 2026 The Android Open Source Project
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

package com.android.systemui.personalcontext.attribution

import android.app.personalcontext.PersonalContextManager
import android.app.personalcontext.hint.AttributionHint
import android.app.personalcontext.insight.ContextInsight
import android.app.personalcontext.understander.AttributionRequest
import android.content.Context
import android.os.Bundle
import android.os.ServiceManager
import android.service.personalcontext.embedded.InsightSurfaceClient
import android.service.personalcontext.embedded.InsightSurfaceSession
import android.service.personalcontext.embedded.InsightSurfaceSessionException
import android.service.personalcontext.hint.HintConversionUtils
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.appcompat.app.AlertDialog
import com.android.systemui.res.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.CircularProgressIndicator
import javax.inject.Inject

class AttributionActivity @Inject internal constructor() : ComponentActivity() {

    private var dialog: AlertDialog? = null
    private var surfaceClient: InsightSurfaceClient? = null
    private var session: InsightSurfaceSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        val request: AttributionRequest? =
            intent.getParcelableExtra(
                PersonalContextManager.EXTRA_ATTRIBUTION_REQUEST,
                AttributionRequest::class.java,
            )
        val insight: ContextInsight? = request?.source
        if (insight == null) {
            Log.e(TAG, "AttributionRequest not specified. Finishing activity")
            finish()
            return
        }

        Log.d(TAG, "onCreate: received insight $insight")

        val screenWidth = resources.displayMetrics.widthPixels
        val sidePadding = resources.getDimensionPixelSize(R.dimen.dialog_side_padding)
        val largeDialogWidth = resources.getDimensionPixelSize(R.dimen.large_dialog_width)
        val targetWidth =
            if (largeDialogWidth > 0 && largeDialogWidth != ViewGroup.LayoutParams.MATCH_PARENT) {
                minOf(screenWidth - (sidePadding * 2), largeDialogWidth)
            } else {
                screenWidth - (sidePadding * 2)
            }
        Log.d(TAG, "targetWidth=$targetWidth (screenWidth=$screenWidth)")

        val container = FrameLayout(this)

        val themedContext = ContextThemeWrapper(this, R.style.Theme_AttributionDialog)
        val loadingView =
            CircularProgressIndicator(themedContext).apply {
                isIndeterminate = true
                setIndicatorColor(getColor(com.android.internal.R.color.materialColorPrimary))
                layoutParams =
                    FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            FrameLayout.LayoutParams.WRAP_CONTENT,
                            Gravity.CENTER,
                        )
                        .apply {
                            val margin =
                                resources.getDimensionPixelSize(R.dimen.dialog_side_padding)
                            setMargins(margin, margin, margin, margin)
                        }
            }
        container.addView(loadingView)

        val surfaceView =
            SurfaceView(this).apply {
                setZOrderOnTop(true)
                visibility = View.GONE
                layoutParams =
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    )
            }
        container.addView(surfaceView)

        container.addOnLayoutChangeListener(
            object : View.OnLayoutChangeListener {
                override fun onLayoutChange(
                    v: View,
                    left: Int,
                    top: Int,
                    right: Int,
                    bottom: Int,
                    oldLeft: Int,
                    oldTop: Int,
                    oldRight: Int,
                    oldBottom: Int,
                ) {
                    val availableWidth = right - left
                    if (availableWidth > 0 && surfaceClient == null) {
                        Log.d(TAG, "Container laid out with availableWidth=$availableWidth")
                        try {
                            initSurfaceClient(availableWidth, surfaceView, loadingView, insight)
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to initialize surface client", e)
                            finish()
                        }
                    }
                }
            }
        )

        showDialog(container, targetWidth)
    }

    private fun initSurfaceClient(
        width: Int,
        surfaceView: SurfaceView,
        loadingView: View,
        insight: ContextInsight,
    ) {
        if (isFinishing || isDestroyed) return

        if (ServiceManager.getService(Context.PERSONAL_CONTEXT_SERVICE) == null) {
            Log.d(
                TAG,
                "personal_context service not published, skipping surface client registration",
            )
            return
        }

        surfaceClient =
            InsightSurfaceClient.Builder(this)
                .setMeasureSpecs(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                )
                .addReceiver { serviceInsight ->
                    Log.d(TAG, "Insight received on surface: $serviceInsight")
                    val appInsight = HintConversionUtils.toApp(serviceInsight)
                    if (appInsight != null) {
                        runOnUiThread { onInsightReceived(appInsight) }
                    }
                    true
                }
                .build()

        Log.d(TAG, "Registering InsightSurfaceClient with width=$width")
        surfaceClient?.register(
            mainExecutor,
            object : InsightSurfaceClient.ClientCallback {
                override fun onSessionCreated(session: InsightSurfaceSession) {
                    Log.d(
                        TAG,
                        "onSessionCreated: session=$session, " +
                            "surfacePackage=${session.surfacePackage}",
                    )
                    this@AttributionActivity.session = session
                    session.surfacePackage?.let { surfacePackage ->
                        surfaceView.setChildSurfacePackage(surfacePackage)
                        if (surfaceView.layoutParams.height > 0) {
                            loadingView.visibility = View.GONE
                            surfaceView.visibility = View.VISIBLE
                        }
                    }
                }

                override fun onSessionUpdated(session: InsightSurfaceSession) {
                    Log.d(TAG, "onSessionUpdated: session=$session")
                    this@AttributionActivity.session = session
                }

                override fun onSessionDestroyed(session: InsightSurfaceSession) {
                    Log.d(TAG, "onSessionDestroyed")
                    finish()
                }

                override fun onSizeChanged(width: Int, height: Int) {
                    Log.d(TAG, "onSizeChanged: width=$width, height=$height")
                    surfaceView.layoutParams =
                        FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, height)
                    if (height > 0 && this@AttributionActivity.session?.surfacePackage != null) {
                        loadingView.visibility = View.GONE
                        surfaceView.visibility = View.VISIBLE
                    }
                }

                override fun onError(exception: InsightSurfaceSessionException) {
                    Log.e(TAG, "onError: ${exception.message}", exception)
                    finish()
                }
            },
        )

        Log.d(TAG, "Publishing AttributionHint for insight")
        val attributionHint = AttributionHint(insight)
        val serviceHint = HintConversionUtils.toService(attributionHint)
        if (serviceHint != null) {
            surfaceClient?.publishHints(setOf(serviceHint))
        }
    }

    private fun showDialog(view: View, width: Int) {
        dialog =
            // Use an AlertDialog to keep the keyboard visible when the activity is launched.
            MaterialAlertDialogBuilder(this, R.style.Theme_AttributionDialog)
                .apply {
                    setView(view)
                    setOnDismissListener { finish() }
                }
                .create()
                .apply {
                    window?.setGravity(Gravity.CENTER)
                    show()
                    window?.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
                }
    }

    /** Handles incoming insights from the Understander service. */
    private fun onInsightReceived(insight: ContextInsight) {
        if (AttributionUtils.handleInsightAction(this, insight)) {
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            surfaceClient?.unregister()
        } catch (e: Exception) {
            Log.e(TAG, "Error unregistering InsightSurfaceClient", e)
        }
        surfaceClient = null
        session = null
        dialog?.dismiss()
        dialog = null
    }

    companion object {
        const val TAG = "AttributionActivity"
    }
}
