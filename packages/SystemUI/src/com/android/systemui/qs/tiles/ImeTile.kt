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
 * limitations under the License.
 */

package com.android.systemui.qs.tiles

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.service.quicksettings.Tile
import androidx.lifecycle.coroutineScope
import com.android.internal.logging.MetricsLogger
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.qs.QSTile
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.qs.QSHost
import com.android.systemui.qs.QsEventLogger
import com.android.systemui.qs.logging.QSLogger
import com.android.systemui.qs.tileimpl.QSTileImpl
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfigProvider
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.impl.ime.domain.interactor.ImeTileDataInteractor
import com.android.systemui.qs.tiles.impl.ime.domain.interactor.ImeTileUserActionInteractor
import com.android.systemui.qs.tiles.impl.ime.domain.model.ImeTileModel
import com.android.systemui.qs.tiles.impl.ime.ui.mapper.ImeTileMapper
import com.android.systemui.res.R
import javax.inject.Inject
import kotlinx.coroutines.launch

/** Quick settings tile: IME */
class ImeTile
@Inject
constructor(
    private val host: QSHost,
    private val uiEventLogger: QsEventLogger,
    @param:Background private val backgroundLooper: Looper,
    @param:Main private val mainHandler: Handler,
    private val falsingManager: FalsingManager,
    private val metricsLogger: MetricsLogger,
    private val statusBarStateController: StatusBarStateController,
    private val activityStarter: ActivityStarter,
    private val qsLogger: QSLogger,
    private val qsTileConfigProvider: QSTileConfigProvider,
    private val dataInteractor: ImeTileDataInteractor,
    private val tileMapper: ImeTileMapper,
    private val userActionInteractor: ImeTileUserActionInteractor,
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
    private val config = qsTileConfigProvider.getConfig(TILE_SPEC)

    override fun getTileLabel(): CharSequence = mContext.getString(config.uiConfig.labelRes)

    override fun newTileState(): QSTile.State? {
        return QSTile.State().apply { state = Tile.STATE_INACTIVE }
    }

    override fun handleClick(expandable: Expandable?) {
        lifecycle.coroutineScope.launch {
            // TODO(b/501278779): Investigate & potentially improve user-profile handlings to
            // address potential issues when there's work vs personal profiles.
            userActionInteractor.handleClick(expandable, UserHandle.of(host.userId))
        }
    }

    // TODO(b/501281399): If possible in this qs_new_tile=OFF code path, try to open the language
    // settings page for the currently selected IME (before fallback to overall IME settings page
    // here), once potential user-profile issues have been investigated & addressed (b/501278779).
    override fun getLongClickIntent(): Intent =
        ImeTileUserActionInteractor.OVERALL_IME_SETTINGS_INTENT

    override fun handleUpdateState(state: QSTile.State?, arg: Any?) {
        val model = if (arg is ImeTileModel) arg else dataInteractor.getCurrentTileModel()
        tileState = tileMapper.map(config, model)

        state?.apply {
            this.state = tileState.activationState.legacyState
            icon =
                maybeLoadResourceIcon(
                    (tileState.icon as Icon.Loaded).resId ?: R.drawable.ic_keyboard
                )
            label = tileState.label
            contentDescription = tileState.contentDescription
            expandedAccessibilityClassName = tileState.expandedAccessibilityClassName
        }
    }

    override fun isAvailable(): Boolean {
        return dataInteractor.isAvailable()
    }

    companion object {
        const val TILE_SPEC = "ime"
    }
}
