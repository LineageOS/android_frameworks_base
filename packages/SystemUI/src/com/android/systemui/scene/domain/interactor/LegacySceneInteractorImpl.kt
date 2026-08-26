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
package com.android.systemui.scene.domain.interactor

import android.os.Build
import androidx.compose.runtime.Stable
import androidx.compose.runtime.snapshotFlow
import com.android.app.tracing.coroutines.flow.stateInTraced
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.UserAction
import com.android.compose.animation.scene.UserActionResult
import com.android.systemui.authentication.domain.interactor.AuthenticationInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.deviceentry.domain.interactor.DeviceUnlockedInteractor
import com.android.systemui.deviceentry.domain.interactor.RestrictedModeInteractor
import com.android.systemui.deviceentry.domain.interactor.SupervisionRestrictedModeInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardEnabledInteractor
import com.android.systemui.keyguard.domain.interactor.scenetransition.LockscreenSceneTransitionInteractor
import com.android.systemui.log.table.Diffable
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.log.table.TableRowLogger
import com.android.systemui.scene.data.repository.SceneContainerRepository
import com.android.systemui.scene.domain.resolver.SceneResolver
import com.android.systemui.scene.shared.logger.SceneLogger
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.util.kotlin.pairwise
import com.android.systemui.utils.GlobalWindowManager
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

@SysUISingleton
@Stable
class LegacySceneInteractorImpl
@Inject
constructor(
    @param:Application applicationScope: CoroutineScope,
    repository: SceneContainerRepository,
    logger: SceneLogger,
    sceneFamilyResolvers: Lazy<Map<SceneKey, @JvmSuppressWildcards SceneResolver>>,
    deviceUnlockedInteractor: Lazy<DeviceUnlockedInteractor>,
    keyguardEnabledInteractor: Lazy<KeyguardEnabledInteractor>,
    restrictedModeInteractor: Lazy<RestrictedModeInteractor>,
    supervisionRestrictedModeInteractor: Lazy<SupervisionRestrictedModeInteractor>,
    disabledContentInteractor: DisabledContentInteractor,
    shadeModeInteractor: ShadeModeInteractor,
    authenticationInteractor: Lazy<AuthenticationInteractor>,
    lockscreenSceneTransitionInteractor: Lazy<LockscreenSceneTransitionInteractor>,
    globalWindowManager: GlobalWindowManager,
) :
    SceneInteractorImpl(
        applicationScope,
        repository,
        logger,
        sceneFamilyResolvers,
        deviceUnlockedInteractor,
        keyguardEnabledInteractor,
        restrictedModeInteractor,
        supervisionRestrictedModeInteractor,
        disabledContentInteractor,
        shadeModeInteractor,
        authenticationInteractor,
        lockscreenSceneTransitionInteractor,
        globalWindowManager,
    ),
    LegacySceneInteractor {

    @Deprecated(
        "Prefer the more performant non-Flow version.",
        replaceWith = ReplaceWith("currentSceneAsState"),
    )
    override val currentScene: StateFlow<SceneKey> =
        repository.currentScene.withStaleValueAccessLogging("currentScene.value") {
            currentSceneAsState
        }

    @Deprecated(
        "Prefer the more performant non-Flow version.",
        ReplaceWith("currentOverlaysAsState"),
    )
    override val currentOverlays: StateFlow<Set<OverlayKey>> =
        repository.currentOverlays.withStaleValueAccessLogging("currentOverlays.value") {
            currentOverlaysAsState
        }

    @Deprecated("Prefer the more performant non-Flow version.", ReplaceWith("transitionState"))
    override val transitionStateFlow: StateFlow<ObservableTransitionState> =
        repository.transitionStateFlow
            .onEach { logger.logSceneTransition(it) }
            .stateInTraced(
                name = "transitionState",
                scope = applicationScope,
                started = SharingStarted.Eagerly,
                initialValue = repository.transitionStateFlow.value,
            )

    override val transitioningTo: StateFlow<ContentKey?> =
        transitionStateFlow
            .map { state ->
                when (state) {
                    is ObservableTransitionState.Idle -> null
                    is ObservableTransitionState.Transition -> state.toContent
                }
            }
            .stateInTraced(
                name = "transitioningTo",
                scope = applicationScope,
                started = SharingStarted.Eagerly,
                initialValue = null,
            )

    override val isTransitionUserInputOngoing: StateFlow<Boolean> =
        transitionStateFlow
            .flatMapLatest {
                when (it) {
                    is ObservableTransitionState.Transition -> it.isUserInputOngoing
                    is ObservableTransitionState.Idle -> flowOf(false)
                }
            }
            .stateInTraced(
                name = "isTransitionUserInputOngoing",
                scope = applicationScope,
                started = SharingStarted.Eagerly,
                initialValue = false,
            )

    @Deprecated("Prefer the more performant, non-Flow version.", ReplaceWith("isVisible"))
    override val isVisibleFlow: StateFlow<Boolean> =
        snapshotFlow { isVisible }
            .stateInTraced(
                name = "isVisible",
                scope = applicationScope,
                started = SharingStarted.WhileSubscribed(),
                initialValue = isVisible,
            )

    override val isRemoteUserInteractionOngoing: StateFlow<Boolean> =
        snapshotFlow { repository.isRemoteUserInputOngoing }
            .stateInTraced(
                name = "isRemoteUserInteractorOngoing",
                scope = applicationScope,
                started = SharingStarted.Eagerly,
                initialValue = repository.isRemoteUserInputOngoing,
            )

    override val isSceneContainerUserInputOngoing: StateFlow<Boolean> =
        snapshotFlow { repository.isSceneContainerUserInputOngoing }
            .stateInTraced(
                name = "isSceneContainerUserInputOngoing",
                scope = applicationScope,
                started = SharingStarted.Eagerly,
                initialValue = repository.isSceneContainerUserInputOngoing,
            )

    @Deprecated("Only to be used for compatibility with KeyguardTransitionFramework")
    override val topmostContent: StateFlow<ContentKey> =
        combine(currentScene, currentOverlays, ::determineTopmostContent)
            .stateInTraced(
                name = "topmostContent",
                scope = applicationScope,
                started = SharingStarted.Eagerly,
                initialValue = determineTopmostContent(currentScene.value, currentOverlays.value),
            )

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun transitionProgress(content: ContentKey): Flow<Float> {
        return transitionStateFlow.flatMapLatest { transition ->
            when (transition) {
                is ObservableTransitionState.Idle -> {
                    flowOf(
                        if (
                            transition.currentScene == content ||
                                content in transition.currentOverlays
                        ) {
                            1f
                        } else {
                            0f
                        }
                    )
                }
                is ObservableTransitionState.Transition -> {
                    when {
                        transition.toContent == content -> transition.progress
                        transition.fromContent == content -> transition.progress.map { 1f - it }
                        else -> flowOf(0f)
                    }
                }
            }
        }
    }

    override fun filteredUserActions(
        unfiltered: Flow<Map<UserAction, UserActionResult>>
    ): Flow<Map<UserAction, UserActionResult>> {
        return restrictedModeInteractor
            .get()
            .filteredUserActions(disabledContentInteractor.filteredUserActions(unfiltered))
    }

    override suspend fun hydrateTableLogBuffer(tableLogBuffer: TableLogBuffer) {
        coroutineScope {
            launch {
                currentScene
                    .map { sceneKey -> DiffableSceneKey(key = sceneKey) }
                    .pairwise()
                    .collect { (prev, current) ->
                        tableLogBuffer.logDiffs(prevVal = prev, newVal = current)
                    }
            }

            launch {
                snapshotFlow { transitionState.currentOverlays }
                    .map { overlayKeys -> DiffableOverlayKeys(keys = overlayKeys) }
                    .pairwise()
                    .collect { (prev, current) ->
                        tableLogBuffer.logDiffs(prevVal = prev, newVal = current)
                    }
            }
        }
    }

    private class DiffableSceneKey(private val key: SceneKey) : Diffable<DiffableSceneKey> {
        override fun logDiffs(prevVal: DiffableSceneKey, row: TableRowLogger) {
            row.logChange(columnName = "currentScene", value = key.debugName)
        }
    }

    private class DiffableOverlayKeys(private val keys: Set<OverlayKey>) :
        Diffable<DiffableOverlayKeys> {
        override fun logDiffs(prevVal: DiffableOverlayKeys, row: TableRowLogger) {
            row.logChange(
                columnName = "currentOverlays",
                value = keys.joinToString { key -> key.debugName },
            )
        }
    }

    private fun determineTopmostContent(content: Set<ContentKey>): ContentKey {
        // Assuming allContentKeys is sorted by ascending z-order.
        return checkNotNull(allContentKeys.findLast { it in content }) {
            "Could not find unknown content $content in allContentKeys $allContentKeys"
        }
    }

    /** Optimization for common case where overlays is empty. */
    private fun determineTopmostContent(scene: SceneKey, overlays: Set<OverlayKey>): ContentKey {
        return if (overlays.isEmpty()) {
            scene
        } else {
            determineTopmostContent(overlays)
        }
    }

    override fun setTransitionState(transitionState: Flow<ObservableTransitionState>?) {
        repository.setTransitionState(transitionState)
    }

    override fun resolveSceneFamily(sceneKey: SceneKey): Flow<SceneKey> = flow {
        emitAll(resolveSceneFamilyOrNull(sceneKey) ?: flowOf(sceneKey))
    }

    override fun resolveSceneFamilyOrNull(sceneKey: SceneKey): StateFlow<SceneKey>? =
        sceneFamilyResolvers.get()[sceneKey]?.resolvedScene

    /**
     * Intercepts calls to [StateFlow.value] to detect and log callers receiving a stale value
     * compared to the snapshot-based state provider. The goal is to help debug race conditions in
     * bugreports where [StateFlow.value] != [stateValueProvider]
     */
    private fun <T> StateFlow<T>.withStaleValueAccessLogging(
        propertyDescription: String,
        stateValueProvider: () -> T,
    ): StateFlow<T> {
        if (!Build.isDebuggable()) {
            return this
        }
        val delegate = this
        return object : StateFlow<T> by delegate {
            override val value: T
                get() {
                    val flowValue = delegate.value
                    val stateValue = stateValueProvider()
                    if (flowValue != stateValue) {
                        logger.logStaleValueAccess(
                            propertyName = propertyDescription,
                            flowValue = flowValue,
                            stateValue = stateValue,
                            callerStackTrace = Throwable(),
                        )
                    }
                    return flowValue
                }
        }
    }
}
