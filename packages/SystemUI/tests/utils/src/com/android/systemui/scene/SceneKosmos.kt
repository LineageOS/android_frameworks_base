package com.android.systemui.scene

import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.systemui.accessibility.domain.interactor.accessibilityInteractor
import com.android.systemui.bouncer.domain.interactor.bouncerInteractor
import com.android.systemui.bouncer.ui.composable.bouncerOverlay
import com.android.systemui.brightness.domain.interactor.brightnessMirrorShowingInteractor
import com.android.systemui.classifier.domain.interactor.falsingInteractor
import com.android.systemui.communal.domain.interactor.communalSettingsInteractor
import com.android.systemui.communal.ui.compose.communalScene
import com.android.systemui.desktop.domain.interactor.desktopInteractor
import com.android.systemui.desktop.domain.interactor.desktopModeInteractor
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.deviceentry.domain.interactor.deviceUnlockedInteractor
import com.android.systemui.display.domain.interactor.focusedDisplayInteractor
import com.android.systemui.dreams.ui.composable.dreamScene
import com.android.systemui.haptics.msdl.msdlPlayer
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardTransitionInteractor
import com.android.systemui.keyguard.ui.composable.lockscreenScene
import com.android.systemui.keyguard.ui.transitions.blurConfig
import com.android.systemui.keyguard.ui.viewmodel.lightRevealScrimViewModel
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.Kosmos.Fixture
import com.android.systemui.navigation.domain.interactor.navigationInteractor
import com.android.systemui.notifications.ui.composable.notificationsShadeOverlay
import com.android.systemui.occluded.ui.composable.occludedScene
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.qs.panels.ui.viewmodel.animateQsTilesViewModelFactory
import com.android.systemui.qs.ui.composable.quickSettingsScene
import com.android.systemui.qs.ui.composable.quickSettingsShadeOverlay
import com.android.systemui.quickactions.ui.compose.quickActionOverlay
import com.android.systemui.scene.domain.interactor.navigationBarVisibilityInteractor
import com.android.systemui.scene.domain.interactor.onBootTransitionInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.logger.sceneLogger
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.SceneContainerConfig
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.ui.composable.Overlay
import com.android.systemui.scene.ui.composable.Scene
import com.android.systemui.scene.ui.composable.SceneContainerTransitions
import com.android.systemui.scene.ui.composable.goneScene
import com.android.systemui.scene.ui.viewmodel.SceneContainerHapticsViewModel
import com.android.systemui.scene.ui.viewmodel.SceneContainerViewModel
import com.android.systemui.scene.ui.viewmodel.SceneTransitionBlurViewModel
import com.android.systemui.scene.ui.viewmodel.dualShadeEducationalTooltipsViewModelFactory
import com.android.systemui.scene.ui.viewmodel.lockscreenNotificationsShadeViewModelFactory
import com.android.systemui.scene.ui.viewmodel.sceneContainerPreloadedResourcesViewModel
import com.android.systemui.scene.ui.viewmodel.toBouncerTransitionViewModelFactory
import com.android.systemui.shade.domain.interactor.shadeDisplaysInteractor
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.shade.domain.interactor.shadeModeInteractor
import com.android.systemui.shade.ui.composable.shadeScene
import com.android.systemui.statusbar.domain.interactor.remoteInputInteractor
import com.android.systemui.statusbar.notification.stack.domain.interactor.notificationContainerInteractor
import com.android.systemui.statusbar.ui.systemBarUtilsState
import com.android.systemui.supervision.ui.composable.supervisionScene
import com.android.systemui.util.compose.state.snapshotFlowBuilder
import com.android.systemui.wallpapers.domain.interactor.wallpaperInteractorFaked
import com.android.systemui.wallpapers.ui.viewmodel.wallpaperViewModel
import com.android.systemui.window.domain.interactor.windowRootViewBlurInteractor
import com.android.systemui.window.logging.blurLogger
import com.android.systemui.window.ui.FakeBlurChoreographer
import kotlinx.coroutines.flow.MutableStateFlow

var Kosmos.sceneKeys by Fixture {
    listOf(
        Scenes.Gone,
        Scenes.Supervision,
        Scenes.Communal,
        Scenes.Dream,
        Scenes.Occluded,
        Scenes.Lockscreen,
        Scenes.QuickSettings,
        Scenes.Shade,
    )
}

var Kosmos.scenesByKey by Fixture {
    sceneKeys.associateWith<SceneKey, Scene> {
        when (it) {
            Scenes.Gone -> goneScene
            Scenes.Supervision -> supervisionScene
            Scenes.Lockscreen -> lockscreenScene
            Scenes.QuickSettings -> quickSettingsScene
            Scenes.Shade -> shadeScene
            Scenes.Communal -> communalScene
            Scenes.Dream -> dreamScene
            Scenes.Occluded -> occludedScene
            else -> throw Error("Unknown scene key $it")
        }
    }
}

var Kosmos.sceneNavigationDistances by Fixture {
    mapOf(
        Scenes.Gone to 0,
        Scenes.Supervision to 0,
        Scenes.Lockscreen to 0,
        Scenes.Communal to 1,
        Scenes.Dream to 2,
        Scenes.Occluded to 3,
        Scenes.Shade to 4,
        Scenes.QuickSettings to 5,
    )
}

var Kosmos.initialSceneKey by Fixture { Scenes.Lockscreen }

var Kosmos.overlayKeys by Fixture {
    listOf(
        Overlays.NotificationsShade,
        Overlays.QuickSettingsShade,
        Overlays.Bouncer,
        Overlays.QuickAction,
    )
}

val Kosmos.overlayByKey: Map<OverlayKey, Overlay> by Fixture {
    overlayKeys.associateWith { overlayKey ->
        when (overlayKey) {
            Overlays.Bouncer -> bouncerOverlay
            Overlays.NotificationsShade -> notificationsShadeOverlay
            Overlays.QuickAction -> quickActionOverlay
            Overlays.QuickSettingsShade -> quickSettingsShadeOverlay
            else -> error("${overlayKey.debugName} lacks a mapping to an actual Overlay, add one!")
        }
    }
}

val Kosmos.sceneTransitionsBuilder by Fixture { SceneContainerTransitions() }

var Kosmos.sceneContainerConfig by Fixture {
    SceneContainerConfig(
        sceneKeys = sceneKeys,
        initialSceneKey = initialSceneKey,
        overlayKeys = overlayKeys,
        navigationDistances = sceneNavigationDistances,
        transitionsBuilder = sceneTransitionsBuilder,
    )
}

val Kosmos.transitionState by Fixture {
    MutableStateFlow<ObservableTransitionState>(
        ObservableTransitionState.Idle(sceneContainerConfig.initialSceneKey)
    )
}

val Kosmos.sceneContainerViewModel by Fixture {
    sceneContainerViewModelFactory.create {}.apply { setTransitionState(transitionState) }
}

val Kosmos.fakeBlurChoreographer by Fixture { FakeBlurChoreographer() }

val Kosmos.sceneTransitionBlurViewModel by Fixture {
    SceneTransitionBlurViewModel(
        wallpaperInteractor = wallpaperInteractorFaked,
        communalSettingsInteractor = communalSettingsInteractor,
        windowRootViewBlurInteractor = windowRootViewBlurInteractor,
        keyguardTransitionInteractor = keyguardTransitionInteractor,
        blurConfig = blurConfig,
        blurChoreographer = fakeBlurChoreographer,
        deviceEntryInteractor = deviceEntryInteractor,
        logger = blurLogger,
        focusedDisplayInteractor = focusedDisplayInteractor,
        brightnessMirrorShowingInteractor = brightnessMirrorShowingInteractor,
        keyguardInteractor = keyguardInteractor,
        shadeModeInteractor = shadeModeInteractor,
        desktopModeInteractor = desktopModeInteractor,
        shadeDisplaysInteractor = shadeDisplaysInteractor,
    )
}

val Kosmos.sceneTransitionBlurViewModelFactory by Fixture {
    object : SceneTransitionBlurViewModel.Factory {
        override fun create(): SceneTransitionBlurViewModel {
            return sceneTransitionBlurViewModel
        }
    }
}

val Kosmos.sceneContainerViewModelFactory by Fixture {
    object : SceneContainerViewModel.Factory {
        override fun create(
            motionEventHandlerReceiver: (SceneContainerViewModel.MotionEventHandler?) -> Unit
        ): SceneContainerViewModel =
            SceneContainerViewModel(
                systemBarUtilsState = systemBarUtilsState,
                sceneInteractor = sceneInteractor,
                desktopInteractor = desktopInteractor,
                deviceUnlockedInteractor = deviceUnlockedInteractor,
                falsingInteractor = falsingInteractor,
                powerInteractor = powerInteractor,
                shadeModeInteractor = shadeModeInteractor,
                remoteInputInteractor = remoteInputInteractor,
                navigationBarVisibilityInteractor = navigationBarVisibilityInteractor,
                logger = sceneLogger,
                hapticsViewModelFactory = sceneContainerHapticsViewModelFactory,
                motionEventHandlerReceiver = motionEventHandlerReceiver,
                lightRevealScrim = lightRevealScrimViewModel,
                wallpaperViewModel = wallpaperViewModel,
                keyguardTransitionInteractor = keyguardTransitionInteractor,
                onBootTransitionInteractor = onBootTransitionInteractor,
                notificationContainerInteractor = notificationContainerInteractor,
                preloadedResourcesViewModel = sceneContainerPreloadedResourcesViewModel,
                dualShadeEducationalTooltipsViewModelFactory =
                    dualShadeEducationalTooltipsViewModelFactory,
                animateQsTilesViewModelFactory = animateQsTilesViewModelFactory,
                sceneTransitionBlurViewModelFactory = sceneTransitionBlurViewModelFactory,
                toBouncerTransitionViewModelFactory = toBouncerTransitionViewModelFactory,
                accessibilityInteractor = accessibilityInteractor,
                lockscreenNotificationsShadeViewModelFactory =
                    lockscreenNotificationsShadeViewModelFactory,
                navigationInteractor = navigationInteractor,
                bouncerInteractor = { bouncerInteractor },
            )
    }
}

val Kosmos.sceneContainerHapticsViewModelFactory by Fixture {
    object : SceneContainerHapticsViewModel.Factory {
        override fun create(): SceneContainerHapticsViewModel {
            return SceneContainerHapticsViewModel(
                sceneInteractor = sceneInteractor,
                shadeInteractor = shadeInteractor,
                msdlPlayer = msdlPlayer,
                snapshotFlowBuilder = snapshotFlowBuilder,
            )
        }
    }
}
