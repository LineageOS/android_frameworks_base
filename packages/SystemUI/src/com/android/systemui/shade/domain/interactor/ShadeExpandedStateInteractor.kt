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

package com.android.systemui.shade.domain.interactor

import android.util.Log
import com.android.systemui.dagger.SysUISingleton
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.scene.domain.interactor.SceneInteractor
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.shade.ShadeTraceLogger.traceWaitForExpansion
import com.android.systemui.shade.domain.interactor.ShadeExpandedStateInteractor.ShadeElement
import com.android.systemui.statusbar.quickactions.domain.interactor.QuickActionsInteractor
import com.android.systemui.statusbar.quickactions.shared.model.QuickActionPanelModel
import dagger.Lazy
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Wrapper around [ShadeInteractor] to facilitate expansion and collapse of Notifications and quick
 * settings.
 *
 * Specifically created to simplify [ShadeDisplaysInteractor] logic.
 *
 * NOTE: with [SceneContainerFlag] disabled, [currentlyExpandedElement] will always return `null`!
 */
interface ShadeExpandedStateInteractor {
    /** Returns the expanded [ShadeElement]. If none is, returns null. */
    val currentlyExpandedElement: ShadeElement?

    /** An element from the shade window that can be expanded or collapsed. */
    sealed class ShadeElement {
        /** Expands the shade element, returning when the expansion is done */
        abstract suspend fun expand(reason: String)

        /** Collapses the shade element, returning when the collapse is done. */
        abstract suspend fun collapse(reason: String)
    }
}

private val EXPAND_COLLAPSE_TIMEOUT: Duration = 1.seconds

@SysUISingleton
class ShadeExpandedStateInteractorImpl
@Inject
constructor(
    private val shadeInteractor: ShadeInteractor,
    private val sceneInteractor: SceneInteractor,
    private val notificationElement: NotificationShadeElement,
    private val qsElement: QSShadeElement,
    private val quickActionsInteractor: Lazy<QuickActionsInteractor>,
) : ShadeExpandedStateInteractor {

    override val currentlyExpandedElement: ShadeElement?
        get() =
            if (SceneContainerFlag.isEnabled) {
                when {
                    shadeInteractor.shadeExpansion > 0f -> notificationElement
                    shadeInteractor.qsExpansion > 0f -> qsElement
                    Overlays.QuickAction in sceneInteractor.currentOverlaysAsState -> {
                        val panel = quickActionsInteractor.get().activePanel ?: return null
                        QuickActionsShadeElement(panel, sceneInteractor)
                    }
                    else -> null
                }
            } else {
                null
            }
}

private suspend fun StateFlow<Float>.waitUntil(f: Float, coroutineContext: CoroutineContext) {
    // it's important to not do this in the main thread otherwise it will block any rendering.
    withContext(coroutineContext) {
        withTimeoutOrNull(EXPAND_COLLAPSE_TIMEOUT) {
            traceWaitForExpansion(expansion = f) { first { it == f } }
        }
            ?: Log.e(
                "ShadeExpStateInteractor",
                "Timed out after ${EXPAND_COLLAPSE_TIMEOUT.inWholeMilliseconds}ms while waiting " +
                    "for expansion to match $f. Current one: $value",
            )
    }
}

@SysUISingleton
class NotificationShadeElement
@Inject
constructor(
    private val shadeInteractor: ShadeInteractor,
    @Background private val bgContext: CoroutineContext,
) : ShadeElement() {
    override suspend fun expand(reason: String) {
        if (SceneContainerFlag.isEnabled) {
            shadeInteractor.expandNotificationsShade(reason)
            shadeInteractor.shadeExpansionFlow.waitUntil(1f, bgContext)
        }
    }

    override suspend fun collapse(reason: String) {
        if (SceneContainerFlag.isEnabled) {
            shadeInteractor.collapseNotificationsShade(reason)
            shadeInteractor.shadeExpansionFlow.waitUntil(0f, bgContext)
        }
    }
}

@SysUISingleton
class QSShadeElement
@Inject
constructor(
    private val shadeInteractor: ShadeInteractor,
    @Background private val bgContext: CoroutineContext,
) : ShadeElement() {
    override suspend fun expand(reason: String) {
        if (SceneContainerFlag.isEnabled) {
            shadeInteractor.expandQuickSettingsShade(reason)
            shadeInteractor.qsExpansionFlow.waitUntil(1f, bgContext)
        }
    }

    override suspend fun collapse(reason: String) {
        if (SceneContainerFlag.isEnabled) {
            shadeInteractor.collapseQuickSettingsShade(reason)
            shadeInteractor.qsExpansionFlow.waitUntil(0f, bgContext)
        }
    }
}

class QuickActionsShadeElement(
    val panel: QuickActionPanelModel,
    private val sceneInteractor: SceneInteractor,
) : ShadeElement() {
    override suspend fun expand(reason: String) {
        sceneInteractor.showOverlay(Overlays.QuickAction, reason)
    }

    override suspend fun collapse(reason: String) {
        sceneInteractor.hideOverlay(Overlays.QuickAction, reason)
    }
}
