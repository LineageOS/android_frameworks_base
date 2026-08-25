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

package com.android.systemui.personalcontext

import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToLong

/**
 * Utility class that measures and determines the proper sizing for the surface holding embedded
 * views based on client-provided dimensions.
 */
@Singleton
class VisualizerLayoutEngine @Inject constructor() {

    /** Result of computing layout and sizing decisions for a visualization surface. */
    data class LayoutResult(
        /** The resolved width for the SurfaceControlViewHost surface. */
        val surfaceWidth: Int,

        /** The resolved height for the SurfaceControlViewHost surface. */
        val surfaceHeight: Int,

        /** Whether the content must scroll horizontally. */
        val needsHorizontalScroll: Boolean,

        /** The [ViewGroup.LayoutParams] to apply to the inflated RemoteViews child. */
        val childLayoutParams: ViewGroup.LayoutParams,
    )

    /**
     * Measures the provided [view] against client constraints and computes final surface
     * dimensions, horizontal scroll requirements, and layout parameters.
     *
     * @param view view hierarchy inflated from RemoteViews.
     * @param clientWidthSpec width [View.MeasureSpec] provided by the client
     * @param clientHeightSpec provided [View.MeasureSpec] by the client.
     */
    fun computeLayout(view: View, clientWidthSpec: Int, clientHeightSpec: Int): LayoutResult {
        val originalWidthParam = view.layoutParams?.width ?: ViewGroup.LayoutParams.WRAP_CONTENT
        val originalHeightParam = view.layoutParams?.height ?: ViewGroup.LayoutParams.WRAP_CONTENT

        // We ignore the distinction between AT_MOST and EXACTLY as while the old visualizer API
        // supported these, the public one only supports a max size or unbounded.
        fun resolveSpec(measureSpec: Int): Int =
            if (View.MeasureSpec.getMode(measureSpec) == View.MeasureSpec.UNSPECIFIED) 0
            else View.MeasureSpec.getSize(measureSpec)
        val maxWidth = resolveSpec(clientWidthSpec)
        val maxHeight = resolveSpec(clientHeightSpec)

        val density = view.context.resources.displayMetrics.density
        logDebug {
            "computeLayout start: clientBounds=(maxWidth=${pxToDp(density, maxWidth)}, maxHeight=${pxToDp(density, maxHeight)}), " +
                "originalParams=(${layoutParamToString(density, originalWidthParam)}, ${layoutParamToString(density, originalHeightParam)})"
        }

        val preMeasureWidthSpec =
            when {
                // Client provided unbounded space or content is WRAP_CONTENT, measure width as
                // unbounded to get true content size.
                maxWidth == 0 || originalWidthParam == ViewGroup.LayoutParams.WRAP_CONTENT ->
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                // Concrete width provided, measure with exactly that size.
                originalWidthParam > 0 ->
                    View.MeasureSpec.makeMeasureSpec(originalWidthParam, View.MeasureSpec.EXACTLY)
                // View is MATCH_PARENT, measure with AT_MOST to allow multi-line text to wrap
                // properly.
                else -> View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST)
            }
        // Always use unspecified for first pass to get true content size due to scrolling.
        val preMeasureHeightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(preMeasureWidthSpec, preMeasureHeightSpec)

        val naturalWidth = view.measuredWidth
        val naturalHeight = view.measuredHeight

        logDebug {
            "computeLayout natural sizing: " +
                "preMeasureSpecs=(${specToDpString(density, preMeasureWidthSpec)}, ${specToDpString(density, preMeasureHeightSpec)}) -> " +
                "naturalSize=(${pxToDp(density, naturalWidth)}, ${pxToDp(density, naturalHeight)})"
        }

        // Determine if horizontal overflow scrolling is needed.
        val needsHorizontalScroll =
            // Only need scrolling if the client provided a bounded space (maxWidth > 0).
            (maxWidth > 0) &&
                when {
                    // View specifies concrete size, only need to scroll if that's bigger than the
                    // client's provided space.
                    originalWidthParam > 0 -> originalWidthParam > maxWidth
                    // Don't need to scroll if view specifies MATCH_PARENT.
                    originalWidthParam == ViewGroup.LayoutParams.MATCH_PARENT -> false
                    // View specifies WRAP_CONTENT, scroll if the measured width is larger than the
                    // client's provided space.
                    else -> naturalWidth > maxWidth
                }

        logDebug { "computeLayout needsHorizontalScroll: $needsHorizontalScroll" }

        // Determine final surface size.
        fun computeSurfaceSize(maxSize: Int, naturalSize: Int, originalParam: Int): Int =
            when {
                // Client provided unbounded size, use the measured size.
                maxSize == 0 -> naturalSize
                // View specifies MATCH_PARENT, use client's provided size.
                originalParam == ViewGroup.LayoutParams.MATCH_PARENT -> maxSize
                // Content fits within the provided space, use natural measured size.
                naturalSize in 0..maxSize -> naturalSize
                // Otherwise, view is larger than provided space, use provided space.
                else -> maxSize
            }
        val surfaceWidth = computeSurfaceSize(maxWidth, naturalWidth, originalWidthParam)
        val surfaceHeight = computeSurfaceSize(maxHeight, naturalHeight, originalHeightParam)

        logDebug {
            "computeLayout result: " +
                "surfaceSize=(${pxToDp(density, surfaceWidth)}, ${pxToDp(density, surfaceHeight)}) " +
                "[maxWidth=${pxToDp(density, maxWidth)}, maxHeight=${pxToDp(density, maxHeight)}]"
        }

        // Determine LayoutParams to use when adding the content to EmbeddedHorizontalScrollView.
        val childLayoutParams =
            FrameLayout.LayoutParams(
                // View specifies concrete width, preserve it.
                if (originalWidthParam > 0) originalWidthParam
                // Content scrolls, use WRAP_CONTENT.
                else if (
                    originalWidthParam == ViewGroup.LayoutParams.WRAP_CONTENT &&
                        needsHorizontalScroll
                )
                    ViewGroup.LayoutParams.WRAP_CONTENT
                // Content does not scroll, place with MATCH_PARENT.
                else ViewGroup.LayoutParams.MATCH_PARENT,
                // Always use MATCH_PARENT for height.
                ViewGroup.LayoutParams.MATCH_PARENT,
            )

        return LayoutResult(
            surfaceWidth = surfaceWidth,
            surfaceHeight = surfaceHeight,
            needsHorizontalScroll = needsHorizontalScroll,
            childLayoutParams = childLayoutParams,
        )
    }

    private inline fun logDebug(message: () -> String) {
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, message())
        }
    }

    private fun pxToDp(density: Float, px: Int): String {
        if (px == 0) return "0"
        if (px == Int.MAX_VALUE) return "UNBOUNDED"
        if (density <= 0f) return "${px}px"
        return "${(px / density).roundToLong()}dp"
    }

    private fun specToDpString(density: Float, spec: Int): String {
        val mode = View.MeasureSpec.getMode(spec)
        val size = View.MeasureSpec.getSize(spec)
        val modeStr =
            when (mode) {
                View.MeasureSpec.EXACTLY -> "EXACTLY"
                View.MeasureSpec.AT_MOST -> "AT_MOST"
                View.MeasureSpec.UNSPECIFIED -> "UNSPECIFIED"
                else -> "UNKNOWN"
            }
        return if (mode == View.MeasureSpec.UNSPECIFIED) {
            "UNSPECIFIED"
        } else {
            "$modeStr ${pxToDp(density, size)}"
        }
    }

    private fun layoutParamToString(density: Float, param: Int): String =
        when (param) {
            ViewGroup.LayoutParams.MATCH_PARENT -> "MATCH_PARENT"
            ViewGroup.LayoutParams.WRAP_CONTENT -> "WRAP_CONTENT"
            else -> pxToDp(density, param)
        }

    companion object {
        private const val TAG = "VisualizerSizingEngine"
    }
}
