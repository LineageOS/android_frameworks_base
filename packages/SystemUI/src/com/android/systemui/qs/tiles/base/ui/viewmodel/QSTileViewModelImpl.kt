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
 * limitations under the License.
 */

package com.android.systemui.qs.tiles.base.ui.viewmodel

import android.annotation.SuppressLint
import android.os.UserHandle
import com.android.systemui.Dumpable
import com.android.systemui.Flags.hsuQsChanges
import com.android.systemui.plugins.ActivityStarter
import com.android.systemui.plugins.FalsingManager
import com.android.systemui.plugins.qs.TileDetailsViewModel
import com.android.systemui.qs.flags.QSGlobalLock
import com.android.systemui.qs.tileimpl.domain.interactor.TileLockedInteractor
import com.android.systemui.qs.tiles.base.domain.interactor.DisabledByPolicyInteractor
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileDataInteractor
import com.android.systemui.qs.tiles.base.domain.interactor.QSTileUserActionInteractor
import com.android.systemui.qs.tiles.base.domain.model.DataUpdateTrigger
import com.android.systemui.qs.tiles.base.domain.model.QSTileInput
import com.android.systemui.qs.tiles.base.shared.logging.QSTileLogger
import com.android.systemui.qs.tiles.base.shared.model.QSTileConfig
import com.android.systemui.qs.tiles.base.shared.model.QSTilePolicy
import com.android.systemui.qs.tiles.base.shared.model.QSTileState
import com.android.systemui.qs.tiles.base.shared.model.QSTileUserAction
import com.android.systemui.qs.tiles.base.ui.analytics.QSTileAnalytics
import com.android.systemui.qs.tiles.base.ui.model.QSTileDataToStateMapper
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.util.kotlin.throttle
import com.android.systemui.util.time.SystemClock
import java.io.PrintWriter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.cancellable
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

/**
 * Provides a hassle-free way to implement new tiles according to current System UI architecture
 * standards. This ViewModel is cheap to instantiate and does nothing until its [state] is listened.
 *
 * Don't use this constructor directly. Instead, inject [QSTileViewModelFactory] to create a new
 * instance of this class.
 */
class QSTileViewModelImpl<DATA_TYPE>(
    override val config: QSTileConfig,
    private val userActionInteractor: () -> QSTileUserActionInteractor<DATA_TYPE>,
    private val tileDataInteractor: () -> QSTileDataInteractor<DATA_TYPE>,
    private val mapper: () -> QSTileDataToStateMapper<DATA_TYPE>,
    private val disabledByPolicyInteractor: DisabledByPolicyInteractor,
    private val tileLockedInteractor: TileLockedInteractor,
    private val activityStarter: ActivityStarter,
    userRepository: UserRepository,
    private val falsingManager: FalsingManager,
    private val qsTileAnalytics: QSTileAnalytics,
    private val qsTileLogger: QSTileLogger,
    private val systemClock: SystemClock,
    private val backgroundDispatcher: CoroutineDispatcher,
    uiBackgroundDispatcher: CoroutineDispatcher,
    private val tileScope: CoroutineScope,
    override val tileDetailsViewModel: TileDetailsViewModel? = null,
) : QSTileViewModel, Dumpable {

    private val users: MutableStateFlow<UserHandle> =
        MutableStateFlow(userRepository.getSelectedUserInfo().userHandle)

    @SuppressLint("SharedFlowCreation")
    private val userInputs: MutableSharedFlow<QSTileUserAction> = MutableSharedFlow()

    @SuppressLint("SharedFlowCreation")
    private val forceUpdates: MutableSharedFlow<Unit> = MutableSharedFlow()
    private val spec
        get() = config.tileSpec

    private val tileData: SharedFlow<DATA_TYPE?> = createTileDataFlow()

    override val currentTileUser: Int
        get() = users.value.identifier

    override val state: StateFlow<QSTileState?> =
        combine(tileData, userRepository.isCurrentUserHeadlessSystemUser) {
                data: DATA_TYPE?,
                isCurrentUserHeadlessSystemUser: Boolean ->
                data?.let {
                    mapper().map(config, it).let { state ->
                        if (hsuQsChanges() && isCurrentUserHeadlessSystemUser) {
                                state.copy(
                                    supportedActions =
                                        state.supportedActions.minus(
                                            QSTileState.UserAction.LONG_CLICK
                                        )
                                )
                            } else {
                                state
                            }
                            .also { state -> qsTileLogger.logStateUpdate(spec, state, it) }
                    }
                }
            }
            .flowOn(uiBackgroundDispatcher)
            .stateIn(tileScope, SharingStarted.WhileSubscribed(), null)

    override val isAvailable: StateFlow<Boolean> =
        users
            .flatMapLatest { tileDataInteractor().availability(it) }
            .flowOn(backgroundDispatcher)
            .stateIn(tileScope, SharingStarted.WhileSubscribed(), true)

    override fun forceUpdate() {
        tileScope.launch(context = backgroundDispatcher) { forceUpdates.emit(Unit) }
    }

    override fun onUserChanged(user: UserHandle) {
        users.tryEmit(user)
    }

    override fun onActionPerformed(userAction: QSTileUserAction) {
        qsTileLogger.logUserAction(
            userAction,
            spec,
            tileData.replayCache.isNotEmpty(),
            state.replayCache.isNotEmpty(),
        )
        tileScope.launch(context = backgroundDispatcher) { userInputs.emit(userAction) }
    }

    override fun destroy() {
        tileScope.cancel()
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) =
        with(pw) {
            println("${config.tileSpec.spec}:")
            print("    ")
            println(state.replayCache.lastOrNull().toString())
        }

    private fun createTileDataFlow(): SharedFlow<DATA_TYPE?> =
        users
            .transformLatest { user ->
                coroutineScope {
                    val updateTriggers: Flow<DataUpdateTrigger> =
                        merge(
                                userInputFlow(user),
                                forceUpdates
                                    .map { DataUpdateTrigger.ForceUpdate }
                                    .onEach { qsTileLogger.logForceUpdate(spec) },
                            )
                            .onStart { qsTileLogger.logInitialRequest(spec) }
                            .flowOn(backgroundDispatcher)
                            .stateIn(this, SharingStarted.Eagerly, DataUpdateTrigger.InitialRequest)
                    tileDataInteractor()
                        .tileData(user, updateTriggers)
                        // combine makes sure updateTriggers is always listened even if
                        // tileDataInteractor#tileData doesn't transformLatest on it
                        .combine(updateTriggers) { data, _ -> data }
                        .cancellable()
                        .flowOn(backgroundDispatcher)
                        .collect { emit(it) }
                }
            }
            .distinctUntilChanged()
            .flowOn(backgroundDispatcher)
            .stateIn(tileScope, SharingStarted.WhileSubscribed(), null)

    /**
     * Creates a user input flow which:
     * - filters false inputs with [falsingManager]
     * - takes care of a tile being disable by policy using [disabledByPolicyInteractor]. The
     *   restrictions will be checked sequentially and the first one to block will be considered.
     * - notifies [userActionInteractor] about the action
     * - logs it accordingly using [qsTileLogger] and [qsTileAnalytics]
     *
     * Subscribing to the result flow twice will result in doubling all actions, logs and analytics.
     */
    private fun userInputFlow(user: UserHandle): Flow<DataUpdateTrigger> =
        userInputs
            .filterFalseActions()
            .filterByPolicy(user)
            .throttle(CLICK_THROTTLE_DURATION, systemClock)
            // Skip the input until there is some data
            .mapNotNull { action ->
                val state: QSTileState = state.replayCache.lastOrNull() ?: return@mapNotNull null
                val data: DATA_TYPE = tileData.replayCache.lastOrNull() ?: return@mapNotNull null
                qsTileLogger.logUserActionPipeline(spec, action, state, data)
                qsTileAnalytics.trackUserAction(config, action)

                DataUpdateTrigger.UserInput(QSTileInput(user, action, data))
            }
            .onEach {
                if (
                    QSGlobalLock.isEnabled &&
                        tileLockedInteractor.isTileClickDisallowed(user.identifier, config.tileSpec)
                ) {
                    qsTileAnalytics.trackGlobalLockBouncerShown(config)
                    activityStarter.postQSRunnableDismissingKeyguard {
                        qsTileAnalytics.trackGlobalLockAuthenticated(config)
                        tileScope.launch(backgroundDispatcher) {
                            userActionInteractor().handleInput(it.input)
                        }
                    }
                } else {
                    userActionInteractor().handleInput(it.input)
                }
            }
            .flowOn(backgroundDispatcher)

    /**
     * The restrictions will be checked sequentially and the first one to block will be considered.
     */
    private fun Flow<QSTileUserAction>.filterByPolicy(user: UserHandle): Flow<QSTileUserAction> =
        config.policy.let { policy ->
            when (policy) {
                is QSTilePolicy.NoRestrictions -> this@filterByPolicy
                is QSTilePolicy.Restricted ->
                    filter { action ->
                        policy.userRestrictions.none {
                            val result = disabledByPolicyInteractor.isDisabled(user, it)
                            val handleResult = disabledByPolicyInteractor.handlePolicyResult(result)
                            if (handleResult) {
                                qsTileLogger.logUserActionRejectedByPolicy(action, spec, it)
                            }
                            handleResult
                        }
                    }
            }
        }

    private fun Flow<QSTileUserAction>.filterFalseActions(): Flow<QSTileUserAction> =
        filter { action ->
            val isFalseAction =
                when (action) {
                    is QSTileUserAction.Click,
                    is QSTileUserAction.ToggleClick ->
                        falsingManager.isFalseTap(FalsingManager.LOW_PENALTY)
                    is QSTileUserAction.LongClick ->
                        falsingManager.isFalseLongTap(FalsingManager.LOW_PENALTY)
                }
            if (isFalseAction) {
                qsTileLogger.logUserActionRejectedByFalsing(action, spec)
            }
            !isFalseAction
        }

    private companion object {
        const val CLICK_THROTTLE_DURATION = 200L
    }
}
