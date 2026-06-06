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

package com.android.systemui.notetask.quickaffordance

import android.content.Context
import android.content.Intent
import android.hardware.input.InputSettings
import android.os.Build
import android.os.UserHandle
import android.os.UserManager
import android.util.Log
import com.android.keyguard.KeyguardUpdateMonitor
import com.android.keyguard.KeyguardUpdateMonitorCallback
import com.android.systemui.Flags
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.ContentDescription
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.keyguard.data.quickaffordance.BuiltInKeyguardQuickAffordanceKeys
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig.LockScreenState
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig.OnTriggeredResult
import com.android.systemui.keyguard.data.quickaffordance.KeyguardQuickAffordanceConfig.PickerScreenState
import com.android.systemui.keyguard.data.repository.KeyguardQuickAffordanceRepository
import com.android.systemui.notetask.LaunchNotesRoleSettingsTrampolineActivity.Companion.ACTION_MANAGE_NOTES_ROLE_FROM_QUICK_AFFORDANCE
import com.android.systemui.notetask.LockscreenNoteTakingAvailability
import com.android.systemui.notetask.NoteTaskController
import com.android.systemui.notetask.NoteTaskEnabledKey
import com.android.systemui.notetask.NoteTaskEntryPoint.QUICK_AFFORDANCE
import com.android.systemui.notetask.NoteTaskInfoResolver
import com.android.systemui.notetask.NoteTaskSetConsentActivity
import com.android.systemui.notetask.NoteTaskUserResolver
import com.android.systemui.notetask.repository.NotesRoleChangedRepository
import com.android.systemui.res.R
import com.android.systemui.shared.customization.data.content.CustomizationProviderContract as Contract
import com.android.systemui.stylus.StylusManager
import dagger.Lazy
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class NoteTaskQuickAffordanceConfig
@Inject
constructor(
    private val context: Context,
    private val controller: NoteTaskController,
    private val noteTaskInfoResolver: NoteTaskInfoResolver,
    private val stylusManager: Lazy<StylusManager>,
    private val keyguardMonitor: KeyguardUpdateMonitor,
    private val userManager: UserManager,
    private val lazyRepository: Lazy<KeyguardQuickAffordanceRepository>,
    private val lockscreenNoteTakingAvailability: LockscreenNoteTakingAvailability,
    private val userResolver: NoteTaskUserResolver,
    @NoteTaskEnabledKey private val isEnabled: Boolean,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
    @Application private val applicationScope: CoroutineScope,
    private val notesRoleChangedRepository: NotesRoleChangedRepository,
) : KeyguardQuickAffordanceConfig {

    override val key = BuiltInKeyguardQuickAffordanceKeys.CREATE_NOTE

    private val isDefaultNotesAppSetForQuickAffordanceFlow =
        notesRoleChangedRepository.notesRoleHolderChangedForUserFlow
            .onStart { emit(UserHandle.ALL) } // Force calculates initial state
            .map {
                val user = userResolver.getUserForHandlingNoteTaking(QUICK_AFFORDANCE)
                noteTaskInfoResolver.resolveInfo(QUICK_AFFORDANCE, user = user) != null
            }
            .stateIn(applicationScope, SharingStarted.WhileSubscribed(), initialValue = false)

    fun setupNoteShortcutAvailabilityRefresh() {
        applicationScope.launch(backgroundDispatcher) {
            isDefaultNotesAppSetForQuickAffordanceFlow.collect { _ ->
                val user = userResolver.getUserForHandlingNoteTaking(QUICK_AFFORDANCE)
                val targetUser = userResolver.resolveParentUserIfManaged(user) ?: user
                val targetContext = context.createContextAsUser(targetUser, 0)
                targetContext.contentResolver.notifyChange(
                    Contract.LockScreenQuickAffordances.AffordanceTable.URI,
                    /* observer= */ null,
                )
            }
        }
    }

    private val pickerNameResourceId = R.string.note_task_button_label

    override fun pickerName(): String = context.getString(pickerNameResourceId)

    override val pickerIconResourceId = R.drawable.ic_note_task_shortcut_keyguard

    // Due to a dependency cycle with KeyguardQuickAffordanceRepository, we need to lazily access
    // the repository when lockScreenState is accessed for the first time.
    override val lockScreenState by lazy {
        val repository = lazyRepository.get()
        val configSelectedFlow = repository.createConfigSelectedFlow(key)
        val stylusEverUsedFlow = stylusManager.get().createStylusEverUsedFlow(context)
        val userUnlockedFlow = userManager.createUserUnlockedFlow(keyguardMonitor)
        combine(
                userUnlockedFlow,
                stylusEverUsedFlow,
                configSelectedFlow,
                isDefaultNotesAppSetForQuickAffordanceFlow,
            ) { isUserUnlocked, isStylusEverUsed, isConfigSelected, isDefaultNotesAppSet ->
                logDebug { "lockScreenState:isUserUnlocked=$isUserUnlocked" }
                logDebug { "lockScreenState:isStylusEverUsed=$isStylusEverUsed" }
                logDebug { "lockScreenState:isConfigSelected=$isConfigSelected" }
                logDebug { "lockScreenState:isDefaultNotesAppSet=$isDefaultNotesAppSet" }

                val isCustomLockScreenShortcutEnabled =
                    context.resources.getBoolean(R.bool.custom_lockscreen_shortcuts_enabled)
                val isShortcutSelectedOrDefaultEnabled =
                    if (isCustomLockScreenShortcutEnabled) {
                        isConfigSelected
                    } else {
                        isStylusEverUsed
                    }
                logDebug {
                    "lockScreenState:isCustomLockScreenShortcutEnabled=" +
                        isCustomLockScreenShortcutEnabled
                }
                logDebug {
                    "lockScreenState:isShortcutSelectedOrDefaultEnabled=" +
                        isShortcutSelectedOrDefaultEnabled
                }
                if (
                    isEnabled &&
                        isUserUnlocked &&
                        isDefaultNotesAppSet &&
                        isShortcutSelectedOrDefaultEnabled &&
                        lockscreenNoteTakingAvailability.isLockscreenNoteTakingEnabled()
                ) {
                    val contentDescription = ContentDescription.Resource(pickerNameResourceId)
                    val icon = Icon.Resource(pickerIconResourceId, contentDescription)
                    LockScreenState.Visible(icon)
                } else {
                    LockScreenState.Hidden
                }
            }
            .onEach { state -> logDebug { "lockScreenState=$state" } }
    }

    override suspend fun getPickerScreenState(): PickerScreenState {
        val user = userResolver.getUserForHandlingNoteTaking(QUICK_AFFORDANCE)
        val isDefaultNotesAppSet =
            noteTaskInfoResolver.resolveInfo(QUICK_AFFORDANCE, user = user) != null
        return when {
            !isEnabled ||
                !lockscreenNoteTakingAvailability.shouldShowNotesInLockscreenShortcutPicker() ->
                PickerScreenState.UnavailableOnDevice

            !isDefaultNotesAppSet ->
                PickerScreenState.Disabled(
                    enablementExplanation =
                        context.getString(
                            R.string.notes_app_quick_affordance_unavailable_explanation
                        ),
                    enablementActionText =
                        context.getString(
                            R.string.keyguard_affordance_enablement_dialog_notes_app_action
                        ),
                    enablementActionIntent =
                        Intent(ACTION_MANAGE_NOTES_ROLE_FROM_QUICK_AFFORDANCE).apply {
                            setPackage(context.packageName)
                        },
                )

            Flags.enabledNotesLockscreenConsentFlow() &&
                !lockscreenNoteTakingAvailability.isLockscreenNoteTakingEnabled() -> {
                PickerScreenState.Disabled(
                    enablementTitle =
                        context.getString(R.string.notes_lockscreen_shortcut_consent_title),
                    enablementExplanation =
                        context.getString(R.string.notes_lockscreen_shortcut_consent_description),
                    enablementActionText =
                        context.getString(R.string.notes_lockscreen_shortcut_consent_action),
                    enablementActionIntent =
                        Intent(context, NoteTaskSetConsentActivity::class.java).apply {
                            setPackage(context.packageName)
                            putExtra(
                                NoteTaskSetConsentActivity.EXTRA_CONSENT_RESULT,
                                NoteTaskSetConsentActivity.ConsentResult.ACCEPTED.name,
                            )
                        },
                    enablementCancelIntent =
                        Intent(context, NoteTaskSetConsentActivity::class.java).apply {
                            setPackage(context.packageName)
                            putExtra(
                                NoteTaskSetConsentActivity.EXTRA_CONSENT_RESULT,
                                NoteTaskSetConsentActivity.ConsentResult.CANCELED.name,
                            )
                        },
                )
            }

            else -> PickerScreenState.Default()
        }
    }

    override fun onTriggered(expandable: Expandable?): OnTriggeredResult {
        controller.showNoteTask(entryPoint = QUICK_AFFORDANCE)
        return OnTriggeredResult.Handled(true)
    }
}

private fun UserManager.createUserUnlockedFlow(monitor: KeyguardUpdateMonitor) = callbackFlow {
    trySendBlocking(isUserUnlocked)
    val callback =
        object : KeyguardUpdateMonitorCallback() {
            override fun onUserUnlocked() {
                trySendBlocking(isUserUnlocked)
            }
        }
    monitor.registerCallback(callback)
    awaitClose { monitor.removeCallback(callback) }
}

private fun StylusManager.createStylusEverUsedFlow(context: Context) = callbackFlow {
    trySendBlocking(InputSettings.isStylusEverUsed(context))
    val callback =
        object : StylusManager.StylusCallback {
            override fun onStylusFirstUsed() {
                trySendBlocking(InputSettings.isStylusEverUsed(context))
            }
        }
    registerCallback(callback)
    awaitClose { unregisterCallback(callback) }
}

private fun KeyguardQuickAffordanceRepository.createConfigSelectedFlow(key: String) =
    selections.map { selected ->
        selected.values.flatten().any { selectedConfig -> selectedConfig.key == key }
    }

private inline fun Any.logDebug(message: () -> String) {
    if (Build.IS_DEBUGGABLE) Log.d(this::class.java.simpleName, message())
}
