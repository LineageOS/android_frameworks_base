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

package com.android.systemui.agenticon.domain.interactor

import android.app.PendingIntent
import android.app.StatusBarManager
import android.app.role.OnRoleHoldersChangedListener
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.UserHandle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.shared.AgentIconLog
import com.android.systemui.agenticon.shared.StatusBarAgentIcon
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.common.domain.interactor.PackageChangeInteractor
import com.android.systemui.common.shared.model.PackageChangeModel
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.log.LogBuffer
import com.android.systemui.log.core.Logger
import com.android.systemui.packagemanager.isComponentActuallyEnabled
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.user.domain.interactor.UserLockedInteractor
import java.util.concurrent.Executor
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapConcat
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Interactor that provides updates on the current assistant app's default agent-task icon & intent.
 */
@SysUISingleton
@OptIn(ExperimentalCoroutinesApi::class)
class CurrentAssistantInteractor
@Inject
constructor(
    @Application private val applicationContext: Context,
    private val roleManager: RoleManager,
    private val userSystemPackageManager: PackageManager,
    private val selectedUserInteractor: SelectedUserInteractor,
    private val userLockedInteractor: UserLockedInteractor,
    private val packageChangeInteractor: PackageChangeInteractor,
    @Background private val backgroundScope: CoroutineScope,
    @Background private val backgroundExecutor: Executor,
    private val agentIconInteractor: AgentIconInteractor,
    @AgentIconLog logBuffer: LogBuffer,
) : CoreStartable, HydratedActivatable(traceName = "CurrentAssistantInteractor") {
    private val logger = Logger(logBuffer, "CurrentAssistant")

    private val selectedUserInfo by
        selectedUserInteractor.selectedUserInfo.hydratedStateOf(initialValue = null)

    private var currentAssistantPackageName by mutableStateOf<String?>(null)

    private val assistantRoleChangedListener = OnRoleHoldersChangedListener { roleName, user ->
        if (roleName == RoleManager.ROLE_ASSISTANT) {
            if (user.identifier == selectedUserInteractor.getSelectedUserId()) {
                logger.d({ "#updateCurrentAgentDefaultState via role holder change" }) {}
                updateCurrentAgentDefaultState(user)
            }
        }
    }

    override fun start() {
        if (!StatusBarAgentIcon.isEnabled || !agentIconInteractor.isFeatureSupported) {
            return
        }

        backgroundScope.launch { activate() }

        // Listen for role updates
        roleManager.addOnRoleHoldersChangedListenerAsUser(
            backgroundExecutor,
            assistantRoleChangedListener,
            UserHandle.ALL,
        )

        // Listen for when activities are disabled/enabled. The agent icon must be hidden if the
        // activity associated with the agent icon is disabled.
        backgroundScope.launch {
            selectedUserInteractor.selectedUserInfo
                .flatMapConcat { selectedUser ->
                    packageChangeInteractor.packageChanged(selectedUser.userHandle).filter {
                        it is PackageChangeModel.Changed || it is PackageChangeModel.UpdateFinished
                    }
                }
                .collect { model ->
                    if (model.packageName == currentAssistantPackageName) {
                        logger.d({
                            "#updateCurrentAgentDefaultState via package change. type: $str1"
                        }) {
                            str1 = model::class.simpleName
                        }
                        updateCurrentAgentDefaultState(model.user)
                    }
                }
        }

        // Listen for user changes
        backgroundScope.launch {
            selectedUserInteractor.selectedUserInfo
                .map { it.userHandle }
                .distinctUntilChanged()
                .collect { selectedUserHandle ->
                    logger.d({ "#updateCurrentAgentDefaultState via user switch" }) {}
                    updateCurrentAgentDefaultState(selectedUserHandle)
                }
        }

        // Some information (like role information) is only available after first unlock, so
        // we should also re-fetch on first unlock.
        backgroundScope.launch {
            userLockedInteractor
                .isUserUnlocked(UserHandle.CURRENT)
                .distinctUntilChanged()
                .collect { isUserUnlocked ->
                    selectedUserInfo?.userHandle?.let {
                        if (isUserUnlocked) {
                            logger.d({ "#updateCurrentAgentDefaultState via user unlocked" }) {}
                            updateCurrentAgentDefaultState(it)
                        }
                    }
                }
        }
    }

    private fun updateCurrentAgentDefaultState(user: UserHandle) {
        val assistantPackage =
            roleManager.getRoleHoldersAsUser(RoleManager.ROLE_ASSISTANT, user).firstOrNull()
        currentAssistantPackageName = assistantPackage

        if (assistantPackage == null) {
            logger.i({ "No assistant package set -> defaultState=null" }) {}
            agentIconInteractor.setDefaultAgentState(null)
            return
        }

        val agentTaskMainIntent =
            Intent(StatusBarManager.ACTION_AGENT_TASK_MAIN).apply { `package` = assistantPackage }
        val resolvedActivityInfo =
            userSystemPackageManager.resolveActivityAsUser(agentTaskMainIntent, 0, user.identifier)

        if (resolvedActivityInfo?.activityInfo == null) {
            logger.i({
                "Assistant package $str1 has no ACTION_AGENT_TASK_MAIN -> defaultState=null"
            }) {
                str1 = assistantPackage
            }
            agentIconInteractor.setDefaultAgentState(null)
            return
        }

        val packageManagerForUser =
            if (userSystemPackageManager.userId == user.identifier) {
                userSystemPackageManager
            } else {
                applicationContext.createContextAsUser(user, /* flags= */ 0).packageManager
            }

        val componentEnabled =
            try {
                packageManagerForUser.isComponentActuallyEnabled(resolvedActivityInfo.activityInfo)
            } catch (_: Exception) {
                false
            }

        if (!componentEnabled) {
            logger.i({
                "Assistant package $str1 ACTION_AGENT_TASK_MAIN is disabled -> defaultState=null"
            }) {
                str1 = assistantPackage
            }
            agentIconInteractor.setDefaultAgentState(null)
            return
        }

        val launchActivityIntent =
            Intent().apply {
                setClassName(assistantPackage, resolvedActivityInfo.activityInfo.name)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
        val pendingIntent =
            PendingIntent.getActivity(
                applicationContext,
                0,
                launchActivityIntent,
                PendingIntent.FLAG_MUTABLE or
                    PendingIntent.FLAG_UPDATE_CURRENT or
                    Intent.FILL_IN_SOURCE_BOUNDS,
            )

        val defaultIconInfo =
            AgentDefaultStateModel(
                packageName = assistantPackage,
                icon =
                    UntrustedIconModel(
                        icon =
                            Icon.createWithResource(
                                assistantPackage,
                                resolvedActivityInfo.activityInfo.icon,
                            ),
                        contentDescription =
                            packageManagerForUser
                                .getApplicationLabel(
                                    resolvedActivityInfo.activityInfo.applicationInfo
                                )
                                .toString(),
                        appPackageName = assistantPackage,
                        userId = user.identifier,
                    ),
                clickAction = pendingIntent,
                userId = user.identifier,
            )

        logger.i({
            "Assistant package $str1 has ACTION_AGENT_TASK_MAIN -> defaultState is valid"
        }) {
            str1 = assistantPackage
        }
        agentIconInteractor.setDefaultAgentState(defaultIconInfo)
    }
}
