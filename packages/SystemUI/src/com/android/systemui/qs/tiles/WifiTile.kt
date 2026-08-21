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

package com.android.systemui.qs.tiles

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.service.quicksettings.Tile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.coroutineScope
import com.android.internal.logging.MetricsLogger
import com.android.settingslib.graph.SignalDrawable
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.plugins.qs.TileDetailsViewModel
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.logging.QSLogger
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfigProvider
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.dialog.InternetDetailsViewModel
import com.android.systemui.qs.tiles.impl.wifi.domain.interactor.WifiTileDataInteractor
import com.android.systemui.qs.tiles.impl.wifi.domain.interactor.WifiTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.wifi.domain.model.WifiTileModel
import com.android.systemui.qs.tiles.impl.wifi.ui.mapper.WifiTileMapper
import com.android.systemui.statusbar.pipeline.shared.ui.model.SignalIcon
import com.android.systemui.utils.lifecycle.repeatOnLifecycle
import javax.inject.Inject
import kotlinx.coroutines.launch

/** Quick settings tile: Wifi */
class WifiTile
@Inject
constructor(
    private val host: QSHost,
    private val uiEventLogger: QsEventLogger,
    @Background private val backgroundLooper: Looper,
    @Main private val mainHandler: Handler,
    private val falsingManager: FalsingManager,
    private val metricsLogger: MetricsLogger,
    private val statusBarStateController: StatusBarStateController,
    private val activityStarter: ActivityStarter,
    private val qsLogger: QSLogger,
    private val qsTileConfigProvider: QSTileConfigProvider,
    private val dataInteractor: WifiTileDataInteractor,
    private val tileMapper: WifiTileMapper,
    private val userActionInteractor: WifiTileUserActionInteractor,
    private val internetDetailsViewModelFactory: InternetDetailsViewModel.Factory,
) :
    QSTileImpl<QSTile.State?>(
        host,
        uiEventLogger,
        backgroundLooper,
        mainHandler,
        falsingManager,
        metricsLogger,
        statusBarStateController,
        activityStarter,
        qsLogger,
    ) {

    private lateinit var tileState: QSTileState
    private var lastModel: WifiTileModel? = null
    private val config = qsTileConfigProvider.getConfig(TILE_SPEC)

    init {
        lifecycle.coroutineScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                dataInteractor.tileData().collect { refreshState(it) }
            }
        }
    }

    override fun getTileLabel(): CharSequence = mContext.getString(config.uiConfig.labelRes)

    override fun newTileState(): QSTile.State? {
        return QSTile.State().apply { state = Tile.STATE_INACTIVE }
    }

    override fun handleClick(expandable: Expandable?) {
        lifecycle.coroutineScope.launch { userActionInteractor.handleClick(expandable) }
    }

    override fun handleSecondaryClick(expandable: Expandable?) {
        lifecycle.coroutineScope.launch {
            userActionInteractor.handleSecondaryClick(lastModel, expandable)
        }
    }

    override fun getLongClickIntent(): Intent = userActionInteractor.longClickIntent

    override fun handleUpdateState(state: QSTile.State?, arg: Any?) {
        val model = arg as? WifiTileModel ?: return
        lastModel = model
        tileState = tileMapper.map(config, model)

        checkIfRestrictionEnforcedByAdminOnly(state, UserManager.DISALLOW_CHANGE_WIFI_STATE)

        state?.apply {
            this.state = tileState.activationState.legacyState
            icon =
                (tileState.icon as? Icon.Loaded)?.resId?.let { resId ->
                    maybeLoadResourceIcon(resId)
                } ?: SignalIcon(SignalDrawable.getState(0, 4, false))
            label = tileState.label
            secondaryLabel = tileState.secondaryLabel
            contentDescription = tileState.contentDescription
            expandedAccessibilityClassName = tileState.expandedAccessibilityClassName
            handlesSecondaryClick =
                !state.disabledByPolicy &&
                    tileState.supportedActions.contains(QSTileState.UserAction.TOGGLE_CLICK)
            handlesLongClick =
                !state.disabledByPolicy &&
                    tileState.supportedActions.contains(QSTileState.UserAction.LONG_CLICK)
        }
    }

    override fun getDetailsViewModel(): TileDetailsViewModel {
        return internetDetailsViewModelFactory.create()
    }

    override fun isAvailable(): Boolean {
        return dataInteractor.isAvailable()
    }

    companion object {
        const val TILE_SPEC = "wifi"
    }
}
