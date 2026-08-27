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

package com.android.systemui.statusbar.notification.stack.ui.viewmodel

import android.annotation.SuppressLint
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import com.android.app.tracing.coroutines.launchTraced as launch
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.Scale
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.Flags
import com.android.systemui.dump.DumpManager
import com.android.systemui.headline.shared.StatusBarHeadline
import com.android.systemui.lifecycle.HydratedActivatable
import com.android.systemui.media.controls.domain.pipeline.interactor.MediaCarouselInteractor
import com.android.systemui.media.remedia.ui.viewmodel.MediaViewModel
import com.android.systemui.notifications.stack.emptyshade.ui.composable.EmptyShadeContent
import com.android.systemui.notifications.ui.NotificationPlaceholderStateStorage
import com.android.systemui.notifications.ui.YSpace
import com.android.systemui.notifications.ui.viewmodel.NotificationScrimViewModel
import com.android.systemui.scene.domain.interactor.LegacySceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.ShadeInteractor
import com.android.systemui.shade.domain.interactor.ShadeModeInteractor
import com.android.systemui.shade.shared.model.ShadeMode
import com.android.systemui.statusbar.domain.interactor.RemoteInputInteractor
import com.android.systemui.statusbar.notification.domain.interactor.ActiveNotificationsInteractor
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpMediaAlertInteractor
import com.android.systemui.statusbar.notification.domain.interactor.HeadsUpNotificationInteractor
import com.android.systemui.statusbar.notification.emptyshade.ui.viewmodel.EmptyShadeViewModelImpl
import com.android.systemui.statusbar.notification.shared.EmptyShadeInCompose
import com.android.systemui.statusbar.notification.stack.domain.interactor.NotificationStackAppearanceInteractor
import com.android.systemui.statusbar.notification.stack.shared.model.AccessibilityScrollEvent
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrimBounds
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrimRounding
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrollState
import com.android.systemui.util.kotlin.ActivatableFlowDumper
import com.android.systemui.util.kotlin.ActivatableFlowDumperImpl
import com.android.systemui.wallpapers.domain.interactor.WallpaperFocalAreaInteractor
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import java.util.function.Consumer
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan

/**
 * ViewModel used by the Notification placeholders inside the scene container to update the
 * [NotificationStackAppearanceInteractor], and by extension control the NSSL.
 */
class NotificationsPlaceholderViewModel
@AssistedInject
constructor(
    @param:Assisted private val contentKey: ContentKey,
    private val placeholderStateStorage: NotificationPlaceholderStateStorage,
    private val scrimViewModel: NotificationScrimViewModel,
    private val interactor: NotificationStackAppearanceInteractor,
    activeNotificationsInteractor: ActiveNotificationsInteractor,
    mediaCarouselInteractor: MediaCarouselInteractor,
    private val sceneInteractor: LegacySceneInteractor,
    private val shadeInteractor: ShadeInteractor,
    private val shadeModeInteractor: ShadeModeInteractor,
    private val headsUpNotificationInteractor: HeadsUpNotificationInteractor,
    remoteInputInteractor: RemoteInputInteractor,
    dumpManager: DumpManager,
    private val wallpaperFocalAreaInteractor: WallpaperFocalAreaInteractor,
    val emptyShadeComposer: EmptyShadeContent,
    val emptyShadeViewModelFactory: EmptyShadeViewModelImpl.Factory,
    private val mediaViewModelFactory: MediaViewModel.Factory,
) :
    HydratedActivatable(),
    ActivatableFlowDumper by ActivatableFlowDumperImpl(
        dumpManager = dumpManager,
        tag = "NotificationsPlaceholderViewModel",
    ) {

    val isEmptyShadeVisible =
        if (EmptyShadeInCompose.isEnabled) {
            combine(
                    activeNotificationsInteractor.areAnyNotificationsPresent,
                    mediaCarouselInteractor.hasActiveMedia,
                    shadeModeInteractor.shadeModeFlow,
                ) { anyNotifs, anyMedia, shadeMode ->
                    if (shadeMode is ShadeMode.Dual) {
                        !anyNotifs && !anyMedia
                    } else {
                        !anyNotifs
                    }
                }
                .distinctUntilChanged()
        } else flowOf(false)

    private val activeMediaHuns: Flow<List<HeadsUpMediaAlertInteractor>> =
        headsUpNotificationInteractor.activeHeadsUpRowKeys
            .map { keys -> keys.mapNotNull { headsUpNotificationInteractor.headsUpMedia(it) } }
            .distinctUntilChanged()

    /**
     * Snapshot [State] holding media HUN interactors rendered by Compose.
     *
     * Retains interactors during return animations by combining active keys with [visibleHuns] via
     * [Flow.scan]. This keeps the source HUN container mounted in Compose until the return
     * transition finishes, preventing mid-animation node destruction.
     */
    private val mediaHunsShowing: List<HeadsUpMediaAlertInteractor> by
        combine(activeMediaHuns, headsUpNotificationInteractor.visibleHuns) {
                activeList,
                visibleKeys ->
                Pair(activeList, visibleKeys)
            }
            .scan(emptyMap<String, HeadsUpMediaAlertInteractor>()) {
                cachedMap,
                (activeList, visibleKeys) ->
                val activeMap = activeList.associateBy { it.key }
                val currentKeys = (activeMap.keys + visibleKeys).distinct()
                currentKeys
                    .mapNotNull { key -> activeMap[key] ?: cachedMap[key] }
                    .associateBy { it.key }
            }
            .map { it.values.toList() }
            .distinctUntilChanged()
            .hydratedStateOf(initialValue = emptyList())

    val headsUpMediaAlertViewModel: HeadsUpMediaAlertViewModel?
        get() =
            mediaHunsShowing.firstOrNull()?.let { hun ->
                HeadsUpMediaAlertViewModel(mediaViewModelFactory, hun)
            }

    /** True if an active media HUN is currently showing. */
    private val isMediaHunShowing: Boolean by
        headsUpNotificationInteractor.activeHeadsUpRowKeys
            .map { keys -> keys.any { headsUpNotificationInteractor.headsUpMedia(it) != null } }
            .distinctUntilChanged()
            .hydratedStateOf(initialValue = false)

    /** True if we are swiping media HUN from GoneScene to ShadeScene. */
    val isMediaGoingToShade: Boolean
        get() =
            isMediaHunShowing &&
                sceneInteractor.transitionState.let { state ->
                    state is TransitionState.Transition &&
                        state.toContent == Scenes.Shade &&
                        state.fromContent == Scenes.Gone
                }

    /**
     * Sets y position of notif stack contents. If the media is going to shade, the scroll top is
     * clamped to the bottom of the media bounds in shade. For future refactor of NSSL towards
     * Composables, we should consider moving this clamping logic into a custom transition for the
     * placeholder.
     */
    fun setStackScrollTop(value: Float, stackTopPadding: Float = 0f) {
        val finalValue =
            if (StatusBarHeadline.isEnabled) {
                val bounds = placeholderStateStorage.getShadeMediaBounds()
                val clampedTop = bounds.bottom + stackTopPadding
                if (isMediaGoingToShade && clampedTop > 0) maxOf(value, clampedTop) else value
            } else {
                value
            }
        placeholderStateStorage.setStackScrollTop(contentKey, finalValue)
    }

    fun resetStackScrollTop() {
        placeholderStateStorage.resetStackScrollTop(contentKey)
    }

    fun setStackBounds(space: YSpace) {
        placeholderStateStorage.setStackBounds(contentKey, space)
    }

    fun resetStackBounds() {
        placeholderStateStorage.resetStackBounds(contentKey)
    }

    fun setHeadsUpBounds(space: YSpace) {
        placeholderStateStorage.setHunBounds(contentKey, space)
    }

    fun resetHeadsUpBounds() {
        placeholderStateStorage.resetHunBounds(contentKey)
    }

    fun setShadeMediaBounds(space: YSpace) {
        placeholderStateStorage.setShadeMediaBounds(space)
    }

    fun resetShadeMediaBounds() {
        placeholderStateStorage.resetShadeMediaBounds()
    }

    fun getShadeMediaBounds(): YSpace = placeholderStateStorage.getShadeMediaBounds()

    fun setStackAlpha(value: Float?) {
        placeholderStateStorage.setStackAlpha(contentKey, value)
    }

    fun resetStackAlpha() {
        placeholderStateStorage.resetStackAlpha(contentKey)
    }

    fun setStackScale(value: Scale?) {
        placeholderStateStorage.setStackScale(contentKey, value)
    }

    fun resetStackScale() {
        placeholderStateStorage.resetStackScale(contentKey)
    }

    @Deprecated(
        "Remove once unified_shade_dimensions is enabled by default",
        ReplaceWith("ShadeDimens.Notifications.horizontalAlignment"),
    )
    val horizontalAlignment: Alignment.Horizontal
        get() = shadeModeInteractor.notificationStackHorizontalAlignment

    /**
     * Whether the current gesture is expanding a Notification. If true, the NSSL has already
     * consumed the swipe amount to increase the Notification's size.
     */
    val isCurrentGestureExpandingNotification: Boolean by
        interactor.isCurrentGestureExpandingNotif.hydratedStateOf()

    /** DEBUG: whether the placeholder should be made slightly visible for positional debugging. */
    val isVisualDebuggingEnabled: Boolean = Flags.notificationDebugDrawing()

    /** DEBUG: whether the debug logging should be output. */
    val isDebugLoggingEnabled: Boolean = Flags.notificationDeveloperLogging()

    override suspend fun onActivated() {
        coroutineScope {
            launch { activateFlowDumper() }

            launch {
                var wasShadeExpanded = shadeInteractor.isAnyExpanded.value
                combine(sceneInteractor.transitionStateFlow, shadeInteractor.isAnyExpanded) {
                        transitionState,
                        isAnyExpanded ->
                        Pair(transitionState, isAnyExpanded)
                    }
                    .collect { (transitionState, isAnyExpanded) ->
                        if (transitionState is ObservableTransitionState.Idle) {
                            if (!wasShadeExpanded && isAnyExpanded) {
                                headsUpNotificationInteractor.onShadeExpanded()
                            }
                            wasShadeExpanded = isAnyExpanded
                        }
                    }
            }
        }
    }

    /** @return a [RoundRect] matching the shape of the SingleShade NotificationScrim. */
    fun singleShadeRoundedRect(cornerRadiusPx: Float): RoundRect? {
        return scrimViewModel.scrimBoundsInWindow?.let { shape ->
            RoundRect(
                left = shape.left,
                top = shape.top,
                right = shape.right,
                bottom = shape.bottom,
                topLeftCornerRadius = CornerRadius(cornerRadiusPx),
                topRightCornerRadius = CornerRadius(cornerRadiusPx),
            )
        }
    }

    /** Notifies that the bounds of the notification scrim have changed. */
    fun onScrimBoundsChanged(bounds: Rect?) {
        if (bounds != null) {
            // Note: Do not reset [scrimShapeStorage.scrimBoundsInWindow] on null below.
            // Overlapping STL SharedElement lifecycles (e.g., transition from SceneA to SceneB)
            // can cause SceneA's unPlacement to overwrite SceneB's fresh bounds with a stale null.
            scrimViewModel.scrimBoundsInWindow = bounds
            interactor.setNotificationShadeScrimBounds(
                ShadeScrimBounds(
                    left = bounds.left,
                    top = bounds.top,
                    right = bounds.right,
                    bottom = bounds.bottom,
                )
            )
        } else {
            interactor.setNotificationShadeScrimBounds(null)
        }
    }

    /** Sets the available space */
    fun onConstrainedAvailableSpaceChanged(height: Int) {
        interactor.setConstrainedAvailableSpace(height)
    }

    /** Sets the content alpha for the current state of the brightness mirror */
    fun setAlphaForBrightnessMirror(alpha: Float) {
        interactor.setAlphaForBrightnessMirror(alpha)
    }

    /** True when a HUN is pinned or animating away. */
    val isHeadsUpOrAnimatingAway: Flow<Boolean> =
        headsUpNotificationInteractor.isHeadsUpOrAnimatingAway

    /** Corner rounding of the stack */
    val shadeScrimRounding: Flow<ShadeScrimRounding> =
        interactor.shadeScrimRounding.dumpWhileCollecting("shadeScrimRounding")

    /**
     * The amount [0-1] that the shade or quick settings has been opened. At 0, the shade is closed;
     * at 1, either the shade or quick settings is open.
     */
    val expandFraction: Flow<Float> = shadeInteractor.anyExpansion.dumpValue("expandFraction")

    /**
     * The amount in px that the notification stack should scroll due to internal expansion. This
     * should only happen when a notification expansion hits the bottom of the screen, so it is
     * necessary to scroll up to keep expanding the notification.
     */
    @Suppress("unused")
    @SuppressLint("FlowExposedFromViewModel")
    val syntheticScroll: Flow<Float> =
        interactor.syntheticScroll.dumpWhileCollecting("syntheticScroll")

    /** Whether remote input is currently active for any notification. */
    val isRemoteInputActive = remoteInputInteractor.isRemoteInputActive

    /** The bottom bound of the currently focused remote input notification row. */
    val remoteInputRowBottomBound = remoteInputInteractor.remoteInputRowBottomBound

    val isTrackingHeadsUp = headsUpNotificationInteractor.isTrackingHeadsUp

    /** Updates the current scroll state of the notification shade. */
    fun setScrollState(scrollState: ShadeScrollState) {
        interactor.setScrollState(scrollState)
    }

    /** Sets whether the heads up notification is animating away. */
    fun setHeadsUpAnimatingAway(animatingAway: Boolean) {
        headsUpNotificationInteractor.setHeadsUpAnimatingAway(animatingAway)
    }

    /** Sets whether the heads-up notification is getting tracked. */
    fun setTrackingHeadsUp(isTrackingHeadsUp: Boolean) {
        headsUpNotificationInteractor.setTrackingHeadsUp(isTrackingHeadsUp)
    }

    /** Handles the completion of a vertical swipe-up gesture on the pinned HUN. */
    fun onSwipedUp() {
        val umoHun = headsUpMediaAlertViewModel
        if (umoHun != null) {
            umoHun.onSwipedUp()
        } else {
            headsUpNotificationInteractor.snooze()
        }
    }

    /** Set a consumer for accessibility events to be handled by the placeholder. */
    fun setAccessibilityScrollEventConsumer(consumer: Consumer<AccessibilityScrollEvent>?) {
        interactor.setAccessibilityScrollEventConsumer(consumer)
    }

    fun onLockScreenStackBottomChanged(bottom: Float) {
        wallpaperFocalAreaInteractor.setNotificationStackAbsoluteBottom(bottom)
    }

    @AssistedFactory
    interface Factory {
        fun create(contentKey: ContentKey): NotificationsPlaceholderViewModel
    }
}

// Expansion fraction thresholds (between 0-1f) at which the corresponding value should be
// at its maximum, given they are at their minimum value at expansion = 0f.
object NotificationTransitionThresholds {
    const val EXPANSION_FOR_MAX_SCRIM_ALPHA = 0.3f
    const val EXPANSION_FOR_DELAYED_STACK_FADE_IN = 0.5f
}
