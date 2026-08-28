/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.qs.tiles.dialog

import android.companion.virtualdevice.flags.Flags
import android.content.Context
import android.database.DataSetObserver
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ListAdapter
import android.widget.ListView
import android.widget.TextView
import androidx.asynclayoutinflater.view.AsyncLayoutInflater
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.android.internal.R
import com.android.internal.app.MediaRouteChooserContentManager
import com.android.internal.app.MediaRouteControllerContentManager
import com.android.systemui.res.R as SystemUiR

private val TILE_DETAILS_HORIZONTAL_PADDING = SystemUiR.dimen.tile_details_horizontal_padding
private val TILE_DETAILS_BOTTOM_PADDING = SystemUiR.dimen.tile_details_bottom_padding
private val MAX_CAST_LIST_HEIGHT = 5000.dp

/**
 * Displays the content for the Cast details dialog.
 *
 * @param castDetailsViewModel The ViewModel managing the state and view binding for this content.
 * @param onContentReady Callback invoked when the content is initially updated and ready to be
 *   displayed. This callback is shared between CastChooserView and CastControllerView. Since these
 *   views are mutually exclusive and never display simultaneously, sharing onContentReady() is
 *   safe.
 */
@Composable
fun CastDetailsContent(
    castDetailsViewModel: CastDetailsViewModel,
    onContentReady: () -> Unit = {},
) {
    // The view can be in two states: showing the device chooser or the connected device
    // controller. `viewUpdateKey` is a state that is used to update this ui, when the user
    // disconnects from a device or connects to a new one.
    val showChooser =
        remember(castDetailsViewModel.viewUpdateKey) {
            castDetailsViewModel.shouldShowChooserDialog()
        }

    if (showChooser) {
        val contentManager: MediaRouteChooserContentManager = remember {
            castDetailsViewModel.createChooserContentManager()
        }

        Box(modifier = Modifier.padding(bottom = dimensionResource(TILE_DETAILS_BOTTOM_PADDING))) {
            CastChooserView(contentManager, castDetailsViewModel, onContentReady)
        }
        return
    }

    val contentManager: MediaRouteControllerContentManager = remember {
        castDetailsViewModel.createControllerContentManager()
    }

    Column(
        modifier = Modifier.padding(bottom = dimensionResource(TILE_DETAILS_BOTTOM_PADDING)),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CastControllerView(contentManager, onContentReady)
        CastControllerDisconnectButton(contentManager)
    }
}

@Composable
fun CastChooserView(
    contentManager: MediaRouteChooserContentManager,
    castDetailsViewModel: CastDetailsViewModel,
    onContentReady: () -> Unit,
) {
    val context = LocalContext.current
    val onContentReadyCallback by rememberUpdatedState(onContentReady)
    val state = rememberAsyncDetailsLookaheadState()

    var inflatedView by remember { mutableStateOf<View?>(null) }
    val layoutResId =
        if (Flags.supportSingleAppMirroring()) {
            R.layout.media_route_chooser_dialog_with_consent
        } else {
            R.layout.media_route_chooser_dialog
        }
    LaunchedEffect(context) {
        AsyncLayoutInflater(context).inflate(layoutResId, null) { view, _, _ ->
            inflatedView = view
        }
    }

    if (inflatedView != null) {
        AndroidView(
            // Use heightIn on this AndroidView to ensure it measures to a non-zero height that
            // works
            // within the scrollable area in the `TileDetails`.
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(max = MAX_CAST_LIST_HEIGHT)
                    .then(state.modifier)
                    .testTag(CastDetailsViewModel.CHOOSER_VIEW_TEST_TAG),
            factory = { _ ->
                val view = inflatedView!!
                view.addOnLayoutChangeListener(state.layoutListener)
                (view as? LinearLayout)?.showDividers = LinearLayout.SHOW_DIVIDER_NONE
                contentManager.bindViews(view)
                contentManager.onAttachedToWindow()

                val listContainer = view.findViewById<View>(R.id.media_route_list_container)
                (listContainer?.layoutParams as? LinearLayout.LayoutParams)?.apply {
                    weight = 0.0f
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                    listContainer.layoutParams = this
                }

                val listView = view.findViewById<ListView>(R.id.media_route_list)
                (listView.layoutParams as? LinearLayout.LayoutParams)?.apply {
                    weight = 0.0f
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                    listView.layoutParams = this
                }

                val consentContainer = view.findViewById<View>(R.id.media_route_consent_container)
                consentContainer?.let {
                    val horizontalPadding =
                        context.resources.getDimensionPixelSize(TILE_DETAILS_HORIZONTAL_PADDING)
                    it.setPaddingRelative(
                        horizontalPadding,
                        it.paddingTop,
                        horizontalPadding,
                        it.paddingBottom,
                    )
                }

                customizeView(listView)

                // Hide the subtitle TextView in the empty view.
                val emptyViewSubtitle = view.findViewById<TextView>(R.id.empty_subtitle)
                emptyViewSubtitle.visibility = View.GONE

                // Listen to the adapter data change and `customizeView` when changes occur.
                val adapter = listView.adapter
                val dataObserver =
                    object : DataSetObserver() {
                        override fun onChanged() {
                            super.onChanged()
                            if (adapter?.count != 0) {
                                castDetailsViewModel.setMediaRouteDeviceSubTitle("")
                            }
                            customizeView(listView)
                        }
                    }
                adapter?.registerDataSetObserver(dataObserver)
                listView.tag = Pair(adapter, dataObserver)

                state.isContentReady = true
                onContentReadyCallback()

                view
            },
            onRelease = { view ->
                view.removeOnLayoutChangeListener(state.layoutListener)
                contentManager.onDetachedFromWindow()
                val listView = view.findViewById<ListView>(R.id.media_route_list)
                val (adapter, observer) =
                    listView?.tag as? Pair<ListAdapter?, DataSetObserver?> ?: Pair(null, null)
                adapter?.unregisterDataSetObserver(observer)
            },
        )
    }
}

@Composable
fun CastControllerView(
    contentManager: MediaRouteControllerContentManager,
    onContentReady: () -> Unit,
) {
    val context = LocalContext.current
    val onContentReadyCallback by rememberUpdatedState(onContentReady)
    val state = rememberAsyncDetailsLookaheadState()

    var inflatedView by remember { mutableStateOf<View?>(null) }
    LaunchedEffect(context) {
        AsyncLayoutInflater(context).inflate(R.layout.media_route_controller_dialog, null) {
            view,
            _,
            _ ->
            inflatedView = view
        }
    }

    if (inflatedView != null) {
        AndroidView(
            modifier =
                Modifier.fillMaxWidth()
                    .then(state.modifier)
                    .testTag(CastDetailsViewModel.CONTROLLER_VIEW_TEST_TAG),
            factory = { _ ->
                val view = inflatedView!!
                view.addOnLayoutChangeListener(state.layoutListener)
                contentManager.bindViews(view)
                contentManager.onAttachedToWindow()

                state.isContentReady = true
                onContentReadyCallback()

                view
            },
            onRelease = {
                it.removeOnLayoutChangeListener(state.layoutListener)
                contentManager.onDetachedFromWindow()
            },
        )
    }
}

@Composable
fun CastControllerDisconnectButton(contentManager: MediaRouteControllerContentManager) {
    Button(
        onClick = { contentManager.onDisconnectButtonClick() },
        modifier =
            Modifier.fillMaxWidth()
                .padding(horizontal = dimensionResource(TILE_DETAILS_HORIZONTAL_PADDING)),
    ) {
        Text(text = stringResource(id = SystemUiR.string.quick_settings_cast_disconnect))
    }
}

private fun customizeView(listView: ListView) {
    val context = listView.context

    listView.itemsCanFocus = true

    // This code will run after the ListView has had a chance to complete its layout.
    listView.post {
        val visibleChildCount = listView.childCount
        val adapter = listView.adapter
        val totalItemCount = adapter?.count ?: 0

        if (adapter == null || totalItemCount == 0) {
            return@post
        }

        for (i in 0 until visibleChildCount) {
            val child = listView.getChildAt(i) as LinearLayout
            val adapterPosition = listView.getPositionForView(child)
            if (adapterPosition != ListView.INVALID_POSITION) {
                child.isFocusable = true
                child.defaultFocusHighlightEnabled = false
                child.background = null
                val entry = child.getChildAt(0) as LinearLayout
                entry.background =
                    when {
                        totalItemCount == 1 ->
                            context
                                .getDrawable(SystemUiR.drawable.settingslib_entry_bg_off)
                                ?.mutate()
                        adapterPosition == 0 ->
                            context
                                .getDrawable(SystemUiR.drawable.settingslib_entry_bg_off_start)
                                ?.mutate()
                        adapterPosition == totalItemCount - 1 ->
                            context
                                .getDrawable(SystemUiR.drawable.settingslib_entry_bg_off_end)
                                ?.mutate()
                        else ->
                            context
                                .getDrawable(SystemUiR.drawable.settingslib_entry_bg_off_middle)
                                ?.mutate()
                    }

                setPadding(context, child)

                val titleTextView = entry.requireViewById<TextView>(R.id.text1)
                titleTextView.setTextAppearance(
                    SystemUiR.style.TextAppearance_TileDetailsEntryTitle
                )
                val subTitleTextView = entry.requireViewById<TextView>(R.id.text2)
                subTitleTextView.setTextAppearance(
                    SystemUiR.style.TextAppearance_TileDetailsEntrySubTitle
                )

                // When child items are focusable, AbsListView skips default item click and
                // press handling (!hasExplicitFocusable()). Explicitly attach an OnClickListener
                // to trigger the touch ripple and forward clicks to ListView.performItemClick.
                child.setOnClickListener {
                    val position = listView.getPositionForView(child)
                    if (position != ListView.INVALID_POSITION) {
                        val currentAdapter = listView.adapter
                        val id = currentAdapter?.getItemId(position) ?: position.toLong()
                        listView.performItemClick(child, position, id)
                    }
                }
            }
        }
    }
}

private fun setPadding(context: Context, targetBackgroundView: LinearLayout) {
    val horizontalPadding = context.resources.getDimensionPixelSize(TILE_DETAILS_HORIZONTAL_PADDING)
    targetBackgroundView.setPadding(
        horizontalPadding,
        targetBackgroundView.paddingTop,
        horizontalPadding,
        targetBackgroundView.paddingBottom,
    )
}
