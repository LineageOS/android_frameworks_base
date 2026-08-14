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
package com.android.systemui.statusbar.notification.icon.ui.viewmodel

import android.content.res.Resources
import android.graphics.Rect
import com.android.systemui.dagger.qualifiers.Background
import com.android.systemui.dagger.qualifiers.Main
import com.android.systemui.dump.DumpManager
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.keyguard.domain.interactor.KeyguardInteractor
import com.android.systemui.media.controls.domain.pipeline.interactor.MediaCarouselInteractor
import com.android.systemui.plugins.DarkIconDispatcher
import com.android.systemui.res.R
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.statusbar.chips.ui.model.MultipleOngoingActivityChipsModel
import com.android.systemui.statusbar.chips.ui.viewmodel.OngoingActivityChipsViewModel
import com.android.systemui.statusbar.notification.icon.domain.interactor.StatusBarNotificationIconsInteractor
import com.android.systemui.statusbar.phone.domain.interactor.DarkIconInteractor
import com.android.systemui.statusbar.pipeline.shared.domain.interactor.HomeStatusBarVisibilityInteractor
import com.android.systemui.util.kotlin.FlowDumperImpl
import com.android.systemui.utils.coroutines.flow.flatMapLatestConflated
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart

/** View-model for the row of notification icons displayed in the status bar, */
class NotificationIconContainerStatusBarViewModel
@Inject
constructor(
    @Background private val bgContext: CoroutineContext,
    private val darkIconInteractor: DarkIconInteractor,
    private val ongoingActivityChipsViewModel: OngoingActivityChipsViewModel,
    private val mediaCarouselInteractor: MediaCarouselInteractor,
    homeStatusBarVisibilityInteractor: HomeStatusBarVisibilityInteractor,
    dumpManager: DumpManager,
    iconsInteractor: StatusBarNotificationIconsInteractor,
    keyguardInteractor: KeyguardInteractor,
    @Main resources: Resources,
    shadeInteractor: ShadeInteractor,
) : FlowDumperImpl(dumpManager) {

    private val maxIcons = resources.getInteger(R.integer.max_notif_static_icons)

    /** Are changes to the icon container animated? */
    val animationsEnabled: Flow<Boolean> =
        combine(shadeInteractor.isShadeTouchable, keyguardInteractor.isKeyguardShowing) {
                panelTouchesEnabled,
                isKeyguardShowing ->
                panelTouchesEnabled && !isKeyguardShowing
            }
            .flowOn(bgContext)
            .conflate()
            .distinctUntilChanged()

    /** The colors with which to display the notification icons. */
    fun iconColors(displayId: Int): Flow<NotificationIconColors> {
        return darkIconInteractor
            .darkState(displayId)
            .map { (areas: Collection<Rect>, tint: Int) -> IconColorsImpl(tint, areas) }
            .flowOn(bgContext)
            .conflate()
            .distinctUntilChanged()
    }

    /**
     * True if any ongoing activity chip or media controls are actively displaying in Headline.
     *
     * Drives [NotificationIconsViewData.enableOverflowDot] to suppress the overflow dot whenever
     * Headline occupies status bar real estate. Emits `false` on start so downstream `combine` in
     * [icons] immediately receives an initial value without waiting for upstream flows.
     *
     * Note: This is intentionally broader than [headlineNotifKeys]. Headline items like Media
     * controls or system-only chips (e.g. Screen Record) occupy status bar space but have no
     * associated notification key in [statusBarNotifs]. Deriving `isHeadlineShowing` from
     * `headlineNotifKeys.isNotEmpty()` would incorrectly fail to hide the overflow dot when Media
     * or system chips are active.
     */
    private val isHeadlineShowing: Flow<Boolean> =
        homeStatusBarVisibilityInteractor.canShowHeadline
            .flatMapLatestConflated { canShow ->
                if (canShow) {
                    combine(
                        ongoingActivityChipsViewModel.chips,
                        mediaCarouselInteractor.hasActiveMedia,
                    ) { chips, hasMedia ->
                        chips.active.any { !it.isHidden } || hasMedia
                    }
                } else {
                    flowOf(false)
                }
            }
            .onStart { emit(false) }
            .distinctUntilChanged()

    /**
     * Set of notification keys for notifications currently promoted into Headline chips.
     *
     * Used strictly for deduplicating icons in the notification tray so promoted notifications do
     * not appear as both a Headline chip and a status bar icon. Non-notification chips (such as
     * Screen Record or Media) have no notification key and therefore do not appear in this set.
     */
    private val headlineNotifKeys: Flow<Set<String>> =
        homeStatusBarVisibilityInteractor.canShowHeadline
            .flatMapLatestConflated { canShow ->
                if (canShow) ongoingActivityChipsViewModel.chips else flowOf(null)
            }
            .map { chips -> chips?.activeKeys() ?: emptySet() }
            .onStart { emit(emptySet()) }
            .distinctUntilChanged()

    /** [NotificationIconsViewData] indicating which icons to display in the view. */
    val icons: Flow<NotificationIconsViewData> =
        if (StatusBarHeadline.isEnabled) {
                combine(iconsInteractor.statusBarNotifs, isHeadlineShowing, headlineNotifKeys) {
                    entries,
                    isHeadlineShowing,
                    headlineKeys ->
                    NotificationIconsViewData(
                        visibleIcons =
                            entries
                                .filter { it.notifKey !in headlineKeys }
                                .mapNotNull { it.toIconInfo(it.statusBarIcon) },
                        iconLimit = maxIcons,
                        enableOverflowDot = !isHeadlineShowing,
                    )
                }
            } else {
                iconsInteractor.statusBarNotifs.map { entries ->
                    NotificationIconsViewData(
                        visibleIcons = entries.mapNotNull { it.toIconInfo(it.statusBarIcon) },
                        iconLimit = maxIcons,
                    )
                }
            }
            .flowOn(bgContext)
            .conflate()
            .distinctUntilChanged()
            .dumpWhileCollecting("icons")

    private fun MultipleOngoingActivityChipsModel.activeKeys(): Set<String> =
        active.mapNotNull { chip -> chip.notificationKey?.takeIf { !chip.isHidden } }.toSet()

    private class IconColorsImpl(override val tint: Int, private val areas: Collection<Rect>) :
        NotificationIconColors {
        override fun staticDrawableColor(viewBounds: Rect): Int {
            return if (DarkIconDispatcher.isInAreas(areas, viewBounds)) {
                tint
            } else {
                DarkIconDispatcher.DEFAULT_ICON_TINT
            }
        }
    }
}
