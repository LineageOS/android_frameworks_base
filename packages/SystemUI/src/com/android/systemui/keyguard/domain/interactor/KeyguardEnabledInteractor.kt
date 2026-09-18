/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.keyguard.domain.interactor

import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.SceneKey
import com.android.internal.widget.LockPatternUtils
import com.android.systemui.CoreStartable
import com.android.systemui.authentication.domain.interactor.AuthenticationInteractor
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.keyguard.data.repository.BiometricSettingsRepository
import com.android.systemui.keyguard.data.repository.KeyguardRepository
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.log.table.TableLogBuffer
import com.android.systemui.log.table.logDiffsForTable
import com.android.systemui.power.domain.interactor.PowerInteractor
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.isKeyguardScene
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.util.kotlin.sample
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import dagger.Binds
import dagger.Lazy
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.withContext

/**
 * Logic around the keyguard being enabled, disabled by KeyguardService, or disabled via Settings or
 * adb. If the keyguard is disabled, the lockscreen cannot be shown and the device will go from
 * AOD/DOZING directly to GONE.
 *
 * Keyguard can be disabled by:
 * - apps that hold permission do to so (such as Phone) - surfaced through KeyguardService
 * - selecting Security: "None" in Settings, surfaced through LockPatternUtils
 * - calling `adb shell locksettings set-disabled true` - surfaced through LockPatternUtils. This is
 *   frequently done in tests.
 *
 * Some CTS tests also disable keyguard in onCreate or onStart rather than simply dismissing the
 * keyguard or setting up the device to have Security: "None", for reasons unknown.
 */
@SysUISingleton
class KeyguardEnabledInteractor
@Inject
constructor(
    @Application val scope: CoroutineScope,
    @Background val backgroundDispatcher: CoroutineDispatcher,
    val repository: KeyguardRepository,
    val biometricSettingsRepository: BiometricSettingsRepository,
    private val selectedUserInteractor: SelectedUserInteractor,
    private val lockPatternUtils: LockPatternUtils,
    private val keyguardDismissTransitionInteractor: Lazy<KeyguardDismissTransitionInteractor>,
    private val internalTransitionInteractor: InternalKeyguardTransitionInteractor,
    deviceEntryInteractor: Lazy<DeviceEntryInteractor>,
    authenticationInteractor: AuthenticationInteractor,
    keyguardServiceShowLockscreenInteractor: KeyguardServiceShowLockscreenInteractor,
    private val sceneInteractor: Lazy<LegacySceneInteractor>,
    private val powerInteractor: PowerInteractor,
) : CoreStartable {

    /**
     * Whether the keyguard is enabled for the current user. Since there is no way to listen for
     * events when this changes, check any time the device is on or going to a keyguard scene or
     * switching users.
     */
    private val isKeyguardEnabledForUser: Flow<Boolean> =
        selectedUserInteractor.selectedUser.flatMapLatestConflated { selectedUser ->
            sceneInteractor
                .get()
                .transitionStateFlow
                .map {
                    when (it) {
                        is ObservableTransitionState.Idle -> it.currentScene.isKeyguardScene()
                        is ObservableTransitionState.Transition ->
                            (it.toContent as? SceneKey)?.isKeyguardScene() == true
                    }
                }
                .distinctUntilChanged()
                .map { !lockPatternUtils.isLockScreenDisabled(selectedUser) }
        }

    /**
     * Whether the keyguard is enabled, per [KeyguardService] and [LockPatternUtils]. If the
     * keyguard is not enabled, the lockscreen cannot be shown and the device will go from
     * AOD/DOZING directly to GONE.
     *
     * Keyguard can be disabled by:
     * - apps that hold permission do to so (such as Phone) - surfaced through KeyguardService
     * - selecting Security: "None" in Settings, surfaced through LockPatternUtils
     * - calling `adb shell locksettings set-disabled true` - surfaced through LockPatternUtils This
     *   is frequently done in tests.
     *
     * If the keyguard is disabled while we're locked, we will transition to GONE unless we're in
     * lockdown mode. If the keyguard is re-enabled, we'll transition back to LOCKSCREEN if we were
     * locked when it was disabled.
     */
    val isKeyguardEnabled: StateFlow<Boolean> =
        combine(repository.isKeyguardEnabledPerKeyguardService, isKeyguardEnabledForUser) {
                enabledPerKeyguardService,
                enabledForUser ->
                enabledPerKeyguardService && enabledForUser
            }
            .stateIn(
                scope = scope,
                started = SharingStarted.WhileSubscribed(),
                initialValue =
                    repository.isKeyguardEnabledPerKeyguardService.value &&
                        !lockPatternUtils.isLockScreenDisabled(
                            selectedUserInteractor.getSelectedUserId()
                        ),
            )

    /** Whether we need to show the keyguard when the keyguard is re-enabled. */
    val showKeyguardWhenReenabled: Flow<Boolean> =
        merge(
            // If the keyguard is disabled while we were locked/showing keyguard, we want to re-show
            // it when the keyguard is re-enabled.
            isKeyguardEnabled
                .filter { enabled -> !enabled }
                .sample(biometricSettingsRepository.isCurrentUserInLockdown, ::Pair)
                .map { (_, inLockdown) ->
                    if (SceneContainerFlag.isEnabled) {
                        !deviceEntryInteractor.get().isDeviceEntered.value && !inLockdown
                    } else {
                        val transitionInfo =
                            internalTransitionInteractor.currentTransitionInfoInternal()
                        // ...we hide the keyguard, if it's showing and we're not in lockdown. In
                        // that case, we want to remember that and re-show it when keyguard is
                        // enabled again.
                        transitionInfo.to != KeyguardState.GONE && !inLockdown
                    }
                },
            // keyguardTimeout events are not sent in this case. Listen directly to isAsleep events
            // while keyguard is disabled to determine if keyguard needs to show again
            powerInteractor.isAsleep.transform { isAsleep ->
                if (
                    isAsleep &&
                        !isKeyguardEnabled.value &&
                        authenticationInteractor.authenticationMethod.value.isSecure
                ) {
                    emit(true)
                }
            },
            // If we change to an insecure auth method, any pending re-show should be cleared.
            authenticationInteractor.authenticationMethod
                .map { it.isSecure }
                .distinctUntilChanged()
                .filter { secure -> !secure },
            // If we timeout or lockNow while the keyguard is disabled, we won't show immediately,
            // but need to re-show when we're re-enabled.
            keyguardServiceShowLockscreenInteractor.showNowEvents
                .filter {
                    it == ShowWhileAwakeReason.KEYGUARD_TIMEOUT_WHILE_SCREEN_ON &&
                        !isKeyguardEnabled.value
                }
                .map { true },
        )

    override fun start() {
        /*
         * Whenever keyguard is disabled, transition to GONE unless we're in lockdown or already
         * GONE.
         */
        if (!SceneContainerFlag.isEnabled) {
            scope.launch {
                repository.isKeyguardEnabledPerKeyguardService
                    .filter { enabled -> !enabled }
                    .sample(biometricSettingsRepository.isCurrentUserInLockdown, ::Pair)
                    .collect { (_, inLockdown) ->
                        val currentTransitionInfo =
                            internalTransitionInteractor.currentTransitionInfoInternal()
                        if (currentTransitionInfo.to != KeyguardState.GONE && !inLockdown) {
                            keyguardDismissTransitionInteractor
                                .get()
                                .startDismissKeyguardTransition("keyguard disabled")
                        }
                    }
            }
        }
    }

    fun notifyKeyguardEnabledPerKeyguardService(enabled: Boolean) {
        repository.setKeyguardEnabledPerKeyguardService(enabled)
    }

    /**
     * Whether the keyguard is enabled, evaluated right now.
     *
     * There is unfortunately no callback for [isKeyguardEnabledForUser], which means this can't be
     * a flow, since it's ambiguous when we would query the latest suppression value.
     *
     * After e.g. disabling keyguard through "adb shell locksettings set-disabled",
     * [isKeyguardEnabled] will be stale and still return `true` until a switch to lockscreen or a
     * user switch is attempted, but this will already return `false`
     */
    suspend fun isKeyguardEnabledRightNow(): Boolean {
        return repository.isKeyguardEnabledPerKeyguardService.value && isKeyguardEnabledForUser()
    }

    /**
     * Returns whether the lockscreen is enabled for [userId]. This returns `false` if
     * - it has been disabled through Settings by setting Security: "None"
     * - it has been disabled via "adb shell locksettings set-disabled".
     *
     * Note that the keyguard can still be disabled e.g. by apps even if this returns `true`, see
     * [isKeyguardEnabled].
     *
     * Note that if the lockscreen is currently showing when it becomes disabled, it will remain
     * visible until it's unlocked, at which point it will never re-appear until suppression is
     * removed.
     */
    suspend fun isKeyguardEnabledForUser(
        userId: Int = selectedUserInteractor.getSelectedUserId()
    ): Boolean {
        return withContext(backgroundDispatcher) { !lockPatternUtils.isLockScreenDisabled(userId) }
    }

    suspend fun hydrateTableLogBuffer(tableLogBuffer: TableLogBuffer) {
        isKeyguardEnabled
            .logDiffsForTable(
                tableLogBuffer = tableLogBuffer,
                columnName = "isKeyguardEnabled",
                initialValue = isKeyguardEnabled.value,
            )
            .collect()
    }

    @dagger.Module
    interface Module {
        @Binds
        @IntoMap
        @ClassKey(KeyguardEnabledInteractor::class)
        fun coreStartable(impl: KeyguardEnabledInteractor): CoreStartable
    }
}
