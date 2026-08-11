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

package com.android.systemui.statusbar.quickactions.ime.ui.viewmodel

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.asIcon
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.display.dagger.DisplayId
import com.android.systemui.graphics.ImageLoader
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.res.R
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.statusbar.quickactions.domain.interactor.QuickActionsInteractor
import com.android.systemui.statusbar.quickactions.ime.domain.interactor.ImeIndicatorChipInteractor
import com.android.systemui.statusbar.quickactions.ime.shared.model.ImeIndicatorChipModel
import com.android.systemui.statusbar.quickactions.shared.model.LaunchChipContent
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipId
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionChipModel
import com.android.systemui.statusbar.quickactions.ui.viewmodel.QuickActionChipViewModel
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.mapLatest

/** View model for the IME indicator chip in the status bar. */
class ImeIndicatorChipViewModel
@AssistedInject
constructor(
    @param:Application private val context: Context,
    @Assisted private val displayId: Int,
    private val sceneInteractor: SceneInteractor,
    private val quickActionsInteractor: QuickActionsInteractor,
    private val imeIndicatorChipInteractor: ImeIndicatorChipInteractor,
    private val imageLoader: ImageLoader,
) : QuickActionChipViewModel, HydratedActivatable() {

    override suspend fun onActivated() {
        coroutineScope {
            // ImeIndicator is a QuickActions LaunchChip (not PopupChip), with no associated popups.
            // On click it launches the InputMethodPicker (SystemUI Dialog, via InputMethodManager
            // API) that appears as if it were a StatusBar popup, thus is required to mimic the
            // behaviour of StatusBar popups. In particular, to ensure mutually exclusive visibility
            // with StatusBar popups (NotificationsShade, QuickSettingsShade, QuickActions popups),
            // it needs to be hidden upon showing another popup.
            // TODO: b/518638459 - Migrate ImeIndicator chip to become a PopupChip embedding
            // InputMethodPicker, once the latter is embeddable, then dismantle this workaround.
            snapshotFlow {
                    chip !is QuickActionChipModel.Hidden &&
                        (sceneInteractor.currentOverlaysAsState.isNotEmpty() ||
                            quickActionsInteractor.activePanel?.chipId != null)
                }
                .collect { anotherOverlayIsActiveWhileImeChipIsShown ->
                    if (anotherOverlayIsActiveWhileImeChipIsShown) {
                        imeIndicatorChipInteractor.hideInputMethodPicker(displayId)
                    }
                }
        }
    }

    override val chip: QuickActionChipModel by
        imeIndicatorChipInteractor.chipModel
            .mapLatest { toChipModel(it) }
            .hydratedStateOf(
                traceName = "imeIndicatorChip",
                initialValue = QuickActionChipModel.Hidden(QuickActionChipId.ImeIndicator),
            )

    private suspend fun toChipModel(model: ImeIndicatorChipModel): QuickActionChipModel {
        if (!model.isVisible) {
            return QuickActionChipModel.Hidden(QuickActionChipId.ImeIndicator)
        }

        val subtype = model.selectedSubtype
        val subtypeIcon =
            subtype?.icon?.let { icon ->
                imageLoader
                    .loadDrawable(
                        android.graphics.drawable.Icon.createWithResource(
                            icon.packageName,
                            icon.resId,
                        ),
                        context,
                    )
                    ?.asIcon(resId = icon.resId, resPackage = icon.packageName)
            }

        val content =
            when {
                subtypeIcon != null -> LaunchChipContent.IconOnly(subtypeIcon)
                !subtype?.shortLabel.isNullOrBlank() ->
                    LaunchChipContent.TextAsIcon(subtype!!.shortLabel!!)
                else ->
                    LaunchChipContent.IconOnly(
                        Icon.Resource(
                            R.drawable.ic_keyboard,
                            ContentDescription.Resource(
                                R.string.accessibility_status_bar_input_method_indicator
                            ),
                        )
                    )
            }

        return QuickActionChipModel.LaunchChip(
            chipId = QuickActionChipId.ImeIndicator,
            chipContent = content,
            onClick = {
                // ImeIndicator is a QuickActions LaunchChip (not PopupChip), with no associated
                // popups. It launches InputMethodPicker (SystemUI Dialog, via InputMethodManager
                // API) that appears as if it were a StatusBar popup, thus is required to mimic the
                // behaviour of StatusBar popups. In particular, clicks on ImeIndicator chip should
                // toggle InputMethodPicker, like PopupChip clicks toggling their respective popups.
                // TODO: b/518638459 - Migrate ImeIndicator chip to become a PopupChip embedding
                // InputMethodPicker, once the latter is embeddable, then dismantle this workaround.
                imeIndicatorChipInteractor.toggleInputMethodPicker(displayId)

                // ImeIndicator is a QuickActions LaunchChip (not PopupChip), with no associated
                // popups. It launches InputMethodPicker (SystemUI Dialog, via InputMethodManager
                // API) that appears as if it were a StatusBar popup, thus is required to mimic the
                // behaviour of StatusBar popups. In particular, for mutually exclusive visibility
                // among StatusBar popups, other popups (Notifications, QuickSettings, QuickActions)
                // should close upon ImeIndicator clicks. For unknown reasons however, with >=1 app
                // window open, sometimes they remain open, hence the need to force-close them here.
                // TODO: b/518638459 - Migrate ImeIndicator chip to become a PopupChip embedding
                // InputMethodPicker, once the latter is embeddable, then dismantle this workaround.
                sceneInteractor.currentOverlaysAsState
                    .filter {
                        it in
                            setOf(
                                Overlays.NotificationsShade,
                                Overlays.QuickSettingsShade,
                                Overlays.QuickAction,
                            )
                    }
                    .forEach { overlay ->
                        sceneInteractor.hideOverlay(
                            overlay = overlay,
                            loggingReason = "ImeIndicator onClick",
                        )
                    }
            },
            isSelected =
                model.isInputMethodPickerShown && model.inputMethodPickerDisplayId == displayId,
            contentDescription =
                ContentDescription.Resource(
                    R.string.accessibility_status_bar_input_method_indicator
                ),
        )
    }

    @AssistedFactory
    interface Factory {
        fun create(@DisplayId displayId: Int): ImeIndicatorChipViewModel
    }
}
