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

import android.annotation.UserIdInt
import android.app.role.RoleManager
import android.app.role.mockRoleManager
import android.app.role.roleManager
import android.content.applicationContext
import android.content.mockPackageManager
import android.content.packageManager
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.drawable.Icon
import android.os.UserHandle
import android.provider.Settings
import android.view.accessibility.accessibilityManager
import com.android.systemui.CoreStartable
import com.android.systemui.agenticon.data.repository.agentEgressRepository
import com.android.systemui.agenticon.data.repository.agentIconRepository
import com.android.systemui.agenticon.data.repository.agentIconUiStateRepository
import com.android.systemui.agenticon.data.repository.iconSceneRepository
import com.android.systemui.agenticon.data.repository.shortWhisperSceneRepository
import com.android.systemui.agenticon.shared.agentIconLogger
import com.android.systemui.agenticon.shared.createPendingIntent
import com.android.systemui.agenticon.shared.metrics.agentIconEventLogger
import com.android.systemui.agenticon.shared.model.AgentDefaultStateModel
import com.android.systemui.agenticon.shared.model.UntrustedIconModel
import com.android.systemui.commandqueue.fakeCommandQueuePodInterface
import com.android.systemui.common.domain.interactor.packageChangeInteractor
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.dump.dumpManager
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.backgroundScope
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.statusbar.chips.domain.interactor.privacySensitiveChipInteractor
import com.android.systemui.user.data.repository.userRepository
import com.android.systemui.user.domain.interactor.selectedUserInteractor
import com.android.systemui.user.domain.interactor.userLockedInteractor
import com.android.systemui.util.settings.fakeSettings
import com.android.systemui.util.time.timeSource
import kotlinx.coroutines.CoroutineDispatcher
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever

val Kosmos.agentEgressInteractor: AgentEgressInteractor by Kosmos.Fixture {
    AgentEgressInteractorImpl(
        repository = agentEgressRepository,
        backgroundScope = backgroundScope,
        selectedUserInteractor = selectedUserInteractor,
        logBuffer = agentIconLogger,
    )
}

var Kosmos.iconSceneInteractor: IconSceneInteractor by Kosmos.Fixture {
    IconSceneInteractorImpl(repository = iconSceneRepository)
}

val Kosmos.fakeIconSceneInteractor by Kosmos.Fixture {
    FakeIconSceneInteractor(timeSource = timeSource)
}

val Kosmos.realShortWhisperSceneInteractor by Kosmos.Fixture {
    ShortWhisperSceneInteractorImpl(
        repository = shortWhisperSceneRepository,
        agentIconRepository = agentIconRepository,
        eventLogger = agentIconEventLogger,
        logBuffer = agentIconLogger,
    )
}

var Kosmos.shortWhisperSceneInteractor: ShortWhisperSceneInteractor by Kosmos.Fixture {
    realShortWhisperSceneInteractor
}

val Kosmos.fakeShortWhisperSceneInteractor by Kosmos.Fixture { FakeShortWhisperSceneInteractor() }

val Kosmos.fakeAgentIconInteractor by Kosmos.Fixture { FakeAgentIconInteractor() }

val Kosmos.agentIconApiInteractor by Kosmos.Fixture {
    AgentIconApiInteractor(
        agentIconInteractor = agentIconInteractor,
        iconSceneRepository = iconSceneRepository,
        commandQueue = fakeCommandQueuePodInterface,
        logBuffer = agentIconLogger,
        agentEgressInteractor = agentEgressInteractor,
        backgroundScope = backgroundScope,
        backgroundDispatcher = testDispatcher,
        packageManager = packageManager,
    )
}

val Kosmos.agentIconUiStateInteractor: AgentIconUiStateInteractor by Kosmos.Fixture {
    AgentIconUiStateInteractorImpl(
        backgroundScope = backgroundScope,
        agentIconUiStateRepository = agentIconUiStateRepository,
        privacySensitiveChipInteractor = privacySensitiveChipInteractor,
    )
}

var Kosmos.agentIconUiDispatcher: CoroutineDispatcher by Kosmos.Fixture { testDispatcher }

val Kosmos.realAgentIconInteractor: AgentIconInteractorImpl by Kosmos.Fixture {
    AgentIconInteractorImpl(
        agentIconRepository = agentIconRepository,
        iconSceneRepository = iconSceneRepository,
        shortWhisperSceneRepository = shortWhisperSceneRepository,
        agentIconUiStateInteractor = agentIconUiStateInteractor,
        timeSource = timeSource,
        backgroundScope = backgroundScope,
        backgroundDispatcher = testDispatcher,
        mainDispatcher = testDispatcher,
        logBuffer = agentIconLogger,
        eventLogger = agentIconEventLogger,
        dumpManager = dumpManager,
        uiDispatcher = agentIconUiDispatcher,
        accessibilityManager = accessibilityManager,
    )
}

var Kosmos.agentIconInteractor: AgentIconInteractor by Kosmos.Fixture { realAgentIconInteractor }

val Kosmos.currentAssistantInteractor by Kosmos.Fixture {
    CurrentAssistantInteractor(
        applicationContext = applicationContext,
        roleManager = roleManager,
        userSystemPackageManager = packageManager,
        selectedUserInteractor = selectedUserInteractor,
        userLockedInteractor = userLockedInteractor,
        packageChangeInteractor = packageChangeInteractor,
        backgroundScope = backgroundScope,
        backgroundExecutor = fakeExecutor,
        agentIconInteractor = agentIconInteractor,
        logBuffer = agentIconLogger,
    )
}

val Kosmos.defaultAgentIcon by Kosmos.Fixture { defaultAgentIcon() }

fun Kosmos.defaultAgentIcon(@UserIdInt userId: Int = selectedUserInteractor.getSelectedUserId()) =
    UntrustedIconModel(
        Icon.createWithResource(PACKAGE_NAME, android.R.drawable.ic_menu_add),
        "Default Icon 1",
        PACKAGE_NAME,
        userId,
    )

/** An [AgentDefaultStateModel] for the currentUser */
val Kosmos.defaultAgentIconState by Kosmos.Fixture { defaultAgentIconState() }

fun Kosmos.defaultAgentIconState(
    @UserIdInt userId: Int = selectedUserInteractor.getSelectedUserId()
) =
    AgentDefaultStateModel(
        PACKAGE_NAME,
        userId,
        defaultAgentIcon,
        createPendingIntent(applicationContext),
    )

private const val PACKAGE_NAME = "android"

/**
 * Enable the agenticon setting for the current user, and start the agentIcon repository and
 * interactor
 */
fun Kosmos.enableAgentIconSetting() {
    fakeSettings.putIntForUser(
        Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
        1,
        userRepository.getSelectedUserInfo().userHandle.identifier,
    )
    agentIconRepository.start()
    (agentIconInteractor as? CoreStartable)?.start()
}

/**
 * Disable the agenticon setting for the current user, and start the agentIcon repository and
 * interactor
 */
fun Kosmos.disableAgentIconSetting() {
    fakeSettings.putIntForUser(
        Settings.Secure.STATUS_BAR_AGENT_ICON_ENABLED,
        0,
        userRepository.getSelectedUserInfo().userHandle.identifier,
    )
    agentIconRepository.start()
    (agentIconInteractor as? CoreStartable)?.start()
}

/** Sets the given package name to have the [RoleManager.ROLE_ASSISTANT] role. */
fun Kosmos.setPackageAsAssistantRoleHolderForUser(
    packageName: String?,
    user: UserHandle,
    appLabel: String = DEFAULT_ASSISTANT_APP_LABEL,
    isActivityEnabled: Boolean = true,
) {
    if (packageName != null) {
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
            .thenReturn(listOf(packageName))
        setUpPackageManagerForPackage(
            packageName = packageName,
            appLabel = appLabel,
            isActivityEnabled = isActivityEnabled,
        )
    } else {
        whenever(mockRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), eq(user)))
            .thenReturn(emptyList())
    }
}

/** Sets up package manager to have valid information for [packageName]. */
fun Kosmos.setUpPackageManagerForPackage(
    packageName: String,
    isActivityEnabled: Boolean = true,
    @PackageManager.EnabledState
    componentEnabledSetting: Int = PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
    appLabel: String = DEFAULT_ASSISTANT_APP_LABEL,
) {
    val appInfo = ApplicationInfo().apply { this.packageName = packageName }

    val activityInfo =
        ActivityInfo().apply {
            this.packageName = packageName
            this.name = "$packageName.AgentTaskActivity"
            this.icon = 123
            this.applicationInfo = appInfo
            this.enabled = isActivityEnabled
        }

    val resolveInfo = ResolveInfo().apply { this.activityInfo = activityInfo }

    whenever(mockPackageManager.resolveActivityAsUser(any(), eq(0), any())).thenReturn(resolveInfo)
    whenever(mockPackageManager.getApplicationLabel(eq(appInfo))).thenReturn(appLabel)
    whenever(mockPackageManager.getComponentEnabledSetting(activityInfo.componentName))
        .thenReturn(componentEnabledSetting)
}

private const val DEFAULT_ASSISTANT_APP_LABEL = "Assistant App Label"
