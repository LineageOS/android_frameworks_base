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

package com.android.systemui.supervision.data.repository

import android.annotation.SuppressLint
import android.annotation.WorkerThread
import android.app.admin.DevicePolicyManager
import android.app.role.RoleManager
import android.app.supervision.PackageUsagePolicy
import android.app.supervision.Policy
import android.app.supervision.SupervisionManager
import android.app.supervision.SupervisionManager.SupervisionListener
import android.app.supervision.flags.Flags
import android.content.Context
import android.content.pm.UserInfo
import android.os.UserHandle
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.android.systemui.common.coroutine.ChannelExt.trySendWithFailureLogging
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Application
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.lifecycle.Activatable
import com.android.systemui.lifecycle.ExclusiveActivatable
import com.android.systemui.res.R
import com.android.systemui.supervision.data.model.SupervisionModel
import com.android.systemui.supervision.shared.model.LockMode
import com.android.systemui.supervision.shared.model.RestrictionMode
import com.android.systemui.supervision.shared.model.SupervisionLockStateModel
import com.android.systemui.user.data.repository.UserRepository
import com.android.systemui.utils.coroutines.flow.conflatedCallbackFlow
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import javax.inject.Inject
import javax.inject.Provider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * Source of truth for any info related to the app(s) enforcing supervision (e.g. parental controls)
 * on the device.
 */
interface SupervisionRepository : Activatable {
    /** The current [SupervisionModel] for the current user */
    val supervision: Flow<SupervisionModel>

    /** The active supervision restriction mode (e.g. SCHOOL_TIME, NONE). */
    var restrictionMode: RestrictionMode
    /** The severity level of the active lock (e.g. HARD_LOCK, SOFT_LOCK). */
    var lockMode: LockMode

    /** The current [SupervisionLockStateModel] for the current user. */
    val lockStateDetails: SupervisionLockStateModel
}

@SuppressLint("MissingPermission")
@SysUISingleton
class SupervisionRepositoryImpl
@Inject
constructor(
    private val supervisionManagerProvider: Provider<SupervisionManager?>,
    private val userRepository: UserRepository,
    private val roleManager: RoleManager,
    private val devicePolicyManager: DevicePolicyManager,
    @Application private val context: Context,
    @Background private val backgroundDispatcher: CoroutineDispatcher,
) : ExclusiveActivatable(), SupervisionRepository {
    override var restrictionMode: RestrictionMode by mutableStateOf(RestrictionMode.NONE)

    override var lockMode: LockMode by mutableStateOf(LockMode.HARD_LOCK)
    private var currentModelForUser: SupervisionModel =
        SupervisionModel(
            isSupervisionEnabled = false,
            label = null,
            icon = null,
            disclaimerText = null,
            footerText = null,
        )

    @WorkerThread
    private fun createSupervisionMode(
        isSupervisionEnabledForUser: Boolean,
        userHandle: UserHandle,
    ): SupervisionModel {
        if (!isSupervisionEnabledForUser) {
            return SupervisionModel(
                isSupervisionEnabled = false,
                label = null,
                icon = null,
                disclaimerText = null,
                footerText = null,
            )
        }

        return SupervisionModel(
            isSupervisionEnabled = true,
            label = context.getString(R.string.status_bar_supervision),
            icon = context.getDrawable(R.drawable.ic_pin_supervision),
            disclaimerText = context.getString(R.string.monitoring_description_parental_controls),
            footerText = context.getString(R.string.quick_settings_disclosure_parental_controls),
        )
    }

    override val supervision: Flow<SupervisionModel> =
        userRepository.selectedUserInfo
            .flatMapLatestConflated<UserInfo, SupervisionModel> { userInfo ->
                conflatedCallbackFlow {
                    val supervisionManager = supervisionManagerProvider.get()

                    fun refreshState(isSupervisionEnabled: Boolean? = null) {
                        val isSupervisionEnabledForUser =
                            isSupervisionEnabled
                                ?: supervisionManager?.isSupervisionEnabledForUser(userInfo.id)
                                ?: false
                        currentModelForUser =
                            createSupervisionMode(isSupervisionEnabledForUser, userInfo.userHandle)

                        trySendWithFailureLogging(
                            currentModelForUser,
                            LOG_TAG,
                            "$currentModelForUser",
                        )
                    }

                    class SupervisionStateListener : SupervisionListener() {
                        override fun onSupervisionDisabled(userId: Int) {
                            if (userInfo.id == userId) {
                                refreshState(isSupervisionEnabled = false)
                            }
                        }

                        override fun onSupervisionEnabled(userId: Int) {
                            if (userInfo.id == userId) {
                                refreshState(isSupervisionEnabled = true)
                            }
                        }
                    }

                    // emit initial value
                    refreshState()

                    val listener = SupervisionStateListener()
                    supervisionManager?.registerSupervisionListenerForUser(userInfo.id, listener)

                    awaitClose { supervisionManager?.unregisterSupervisionListener(listener) }
                }
            }
            .flowOn(backgroundDispatcher)

    override var lockStateDetails: SupervisionLockStateModel by
        mutableStateOf(SupervisionLockStateModel(allowedAppsCount = 0, downtimeEndTimeMillis = 0L))
        private set

    override suspend fun onActivated() {
        if (!Flags.enableSupervisionModes()) return
        withContext(backgroundDispatcher) {
            userRepository.selectedUserInfo.collectLatest { userInfo ->
                val supervisionManager = supervisionManagerProvider.get()

                fun refreshState() {
                    val policies = supervisionManager?.policies ?: emptyList()
                    val allowedAppsCount =
                        policies.filterIsInstance<PackageUsagePolicy>().count {
                            it.type == PackageUsagePolicy.TYPE_ALLOWED
                        }
                    val downtimeEndTime = 0L // Placeholder
                    lockStateDetails = SupervisionLockStateModel(allowedAppsCount, downtimeEndTime)
                    if (Log.isLoggable(LOG_TAG, Log.DEBUG)) {
                        Log.d(
                            LOG_TAG,
                            "refreshState (modes): allowedAppsCount=$allowedAppsCount, " +
                                "downtimeEndTime=$downtimeEndTime",
                        )
                    }
                }

                class PolicyListener : SupervisionListener() {
                    override fun onPolicyChanged(policy: Policy) {
                        refreshState()
                    }

                    override fun onSupervisionDisabled(userId: Int) {
                        if (userInfo.id == userId) {
                            refreshState()
                        }
                    }
                }

                refreshState()
                val listener = PolicyListener()
                supervisionManager?.registerSupervisionListenerForUser(userInfo.id, listener)
                try {
                    awaitCancellation()
                } finally {
                    supervisionManager?.unregisterSupervisionListener(listener)
                }
            }
        }
    }

    private companion object {
        const val LOG_TAG = "SupervisionRepository"
    }
}
