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

package com.android.systemui.statusbar.notification.emptyshade.ui.viewmodel

import android.icu.text.MessageFormat
import androidx.annotation.VisibleForTesting
import com.android.app.tracing.coroutines.coroutineScopeTraced
import com.android.systemui.Dumpable
import com.android.systemui.animation.Expandable
import com.android.systemui.common.shared.model.Icon
import com.android.systemui.common.shared.model.Text
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dump.DumpManager
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.notifications.stack.emptyshade.ui.model.IconMessageModel
import com.android.systemui.notifications.stack.emptyshade.ui.viewmodel.EmptyShadeViewModel
import com.android.systemui.res.R
import com.android.systemui.shared.notifications.domain.interactor.NotificationSettingsInteractor
import com.android.systemui.statusbar.notification.NotificationActivityStarter
import com.android.systemui.statusbar.notification.NotificationActivityStarter.SettingsIntent
import com.android.systemui.statusbar.notification.domain.interactor.SeenNotificationsInteractor
import com.android.systemui.statusbar.notification.shared.EmptyShadeInCompose
import com.android.systemui.statusbar.pipeline.mobile.ui.MobileViewLogger.Companion.getIdForLogging
import com.android.systemui.statusbar.policy.domain.interactor.ZenModeInteractor
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.util.kotlin.launchAndDispose
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.io.PrintWriter
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

/** ViewModel for the empty shade (aka the shade content shown when there are no notifications). */
class EmptyShadeViewModelImpl
@AssistedInject
constructor(
    private val zenModeInteractor: ZenModeInteractor,
    private val seenNotificationsInteractor: SeenNotificationsInteractor,
    private val notificationActivityStarter: NotificationActivityStarter,
    private val notificationSettingsInteractor: NotificationSettingsInteractor,
    private val selectedUserInteractor: SelectedUserInteractor,
    @Background private val bgDispatcher: CoroutineDispatcher,
    private val dumpManager: DumpManager,
) : HydratedActivatable(), EmptyShadeViewModel, Dumpable {

    init {
        /* Check if */ EmptyShadeInCompose.isUnexpectedlyInLegacyMode()
    }

    override suspend fun onActivated() {
        coroutineScopeTraced("EmptyShadeViewModel") {
            launchAndDispose {
                // This class could be instantiated in multiple places that render the empty
                // shade view. Using unique logging tags for each instance of this class, to
                // avoid a crash when registering this dumpable from different instances.
                val loggingTag = TAG + getIdForLogging()
                dumpManager.registerNormalDumpable(loggingTag, this@EmptyShadeViewModelImpl)
                DisposableHandle { dumpManager.unregisterDumpable(loggingTag) }
            }
        }
    }

    override val uiState: IconMessageModel by
        getMessageFlow()
            .flowOn(bgDispatcher)
            .hydratedStateOf(
                initialValue =
                    IconMessageModel(
                        message = Text.Resource(R.string.caught_up_shade_text),
                        icon = Icon.Resource(R.drawable.ic_trophy, null),
                    )
            )

    @VisibleForTesting
    val onClick: SettingsIntent by
        getOnClickFlow()
            .flowOn(bgDispatcher)
            .hydratedStateOf(initialValue = SettingsIntent.forNotificationSettings())

    override fun onEmptyShadeClicked(target: Expandable) {
        if (selectedUserInteractor.isCurrentUserHeadlessSystemUser.value) {
            // No-op for headless system user since activities are blocked.
            return
        }

        notificationActivityStarter.startSettingsIntent(target, onClick)
    }

    private fun getMessageFlow(): Flow<IconMessageModel> =
        combine(
                zenModeInteractor.modesHidingNotifications,
                seenNotificationsInteractor.hasFilteredOutSeenNotifications,
            ) { modes, hasFilteredOutSeenNotificationsValue ->
                when {
                    hasFilteredOutSeenNotificationsValue ->
                        IconMessageModel(
                            message = Text.Resource(R.string.unlock_to_see_notif_text),
                            icon = Icon.Resource(R.drawable.ic_friction_lock_closed, null),
                        )
                    modes.main == null ->
                        IconMessageModel(
                            message = Text.Resource(R.string.caught_up_shade_text),
                            icon = Icon.Resource(R.drawable.ic_trophy, null),
                        )
                    else ->
                        IconMessageModel(
                            message =
                                Text.Resolvable(modes) { context, activeModes ->
                                    val locales = context.resources.configuration.locales
                                    val locale =
                                        if (locales.isEmpty) Locale.getDefault() else locales[0]

                                    val msgFormat =
                                        MessageFormat(
                                            context.getString(
                                                R.string.modes_suppressing_shade_text
                                            ),
                                            locale,
                                        )

                                    val args =
                                        mutableMapOf<String, Any>("count" to activeModes.count)
                                    activeModes.main?.name?.let { args["mode"] = it }

                                    msgFormat.format(args)
                                },
                            icon = modes.main.icon,
                        )
                }
            }
            .distinctUntilChanged()

    private fun getOnClickFlow(): Flow<SettingsIntent> {
        return combine(
            zenModeInteractor.modesHidingNotifications,
            notificationSettingsInteractor.isNotificationHistoryEnabled,
        ) { modes, isNotificationHistoryEnabled ->
            if (modes.main != null) {
                if (modes.count == 1) {
                    SettingsIntent.forModeSettings(modes.main.id)
                } else {
                    SettingsIntent.forModesSettings()
                }
            } else {
                if (isNotificationHistoryEnabled) {
                    SettingsIntent.forNotificationHistory()
                } else {
                    SettingsIntent.forNotificationSettings()
                }
            }
        }
    }

    override fun dump(pw: PrintWriter, args: Array<out String>) {
        pw.println("uiState: $uiState")
        pw.println("onClick: $onClick")
    }

    @AssistedFactory
    interface Factory : EmptyShadeViewModel.Factory {
        override fun create(): EmptyShadeViewModelImpl
    }

    companion object {
        private const val TAG = "EmptyShadeViewModel"
    }
}
