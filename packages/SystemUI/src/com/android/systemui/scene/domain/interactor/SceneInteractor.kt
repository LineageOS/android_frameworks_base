package com.android.systemui.scene.domain.interactor

import androidx.compose.runtime.Stable
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.TransitionKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.keyguard.shared.model.KeyguardState
import java.io.PrintWriter

/**
 * Generic business logic and app state accessors for the scene framework.
 *
 * Note that this class should not depend on state or logic of other modules or features. Instead,
 * other feature modules should depend on and call into this class when their parts of the
 * application state change.
 */
@Stable
interface SceneInteractor {
    /**
     * The keys of all scenes and overlays in the container.
     *
     * They will be sorted in z-order such that the last one is the one that should be rendered on
     * top of all previous ones.
     */
    val allContentKeys: List<ContentKey>
    val transitionState: TransitionState
    val currentSceneAsState: SceneKey
        get() = transitionState.currentScene

    /**
     * The current set of overlays to be shown (may be empty).
     *
     * Note that during a transition between overlays, a different set of overlays may be rendered -
     * but only the ones in this set are considered the current overlays.
     */
    val currentOverlaysAsState: Set<OverlayKey>
        get() = transitionState.currentOverlays

    /**
     * The current content that has the highest z-order out of all currently shown scenes and
     * overlays.
     */
    val topmostContentAsState: ContentKey
        get() =
            if (currentOverlaysAsState.isEmpty()) {
                currentSceneAsState
            } else {
                checkNotNull(allContentKeys.findLast { it in currentOverlaysAsState }) {
                    "Could not find unknown content $currentOverlaysAsState " +
                        "in allContentKeys $allContentKeys"
                }
            }

    /**
     * Whether the scene container is visible.
     *
     * This is snapshot-state backed; it will have new values as appropriate, after any of its
     * upstream states has new values.
     *
     * One way to change the value here is to post an [event][Event] through [handleEvent]. There
     * are other ways for this state to have new values, one such way is by transitioning between
     * scenes and/or showing/hiding overlays or by calling other methods in this class like
     * [onTransitionAnimationStart], [onTransitionAnimationCancelled], or
     * [onTransitionAnimationEnd].
     *
     * See the implementation to discover the full list of upstream states that affect this value
     * and the methods that ends up mutating those states.
     */
    val isVisible: Boolean

    /**
     * Requests a scene change to the given scene.
     *
     * The change is animated. Therefore, it will be some time before the UI will switch to the
     * desired scene. Once enough of the transition has occurred, the [currentScene] will become
     * [toScene] (unless the transition is canceled by user action or another call to this method).
     *
     * If [keyguardState] is provided, we'll notify KeyguardTransitionRepository to transition to
     * that state as part of this scene change.
     *
     * If [forceSettleToTargetScene] is `true` and the target scene is the same as the current
     * scene, any current transition will be canceled and an animation to the target scene will be
     * started.
     *
     * If [hideOverlays] is not [HideOverlayCommand.HideNone], any visible overlays (all or some)
     * will be hidden (with transition), even if the scene change is rejected.
     */
    fun changeScene(
        toScene: SceneKey,
        loggingReason: String,
        transitionKey: TransitionKey? = null,
        keyguardState: KeyguardState? = null,
        forceSettleToTargetScene: Boolean = false,
        hideOverlays: HideOverlayCommand = HideOverlayCommand.HideAll,
    )

    /** Jvm overloads version of [changeScene] */
    fun changeScene(toScene: SceneKey, loggingReason: String) {
        changeScene(toScene, loggingReason, null, null, false, HideOverlayCommand.HideAll)
    }

    /**
     * Snaps to [Scenes.Gone] and does not validate the scene change, since the unlocked power
     * gesture has the authority to unilaterally unlock the device. We don't want to wait for device
     * unlocked flows to emit, so we start the scene transition as we unlock.
     *
     * DO NOT USE THIS FOR ANY OTHER REASON. The unlocked power gesture is a special case since the
     * first power button tap can instantly lock the device, while the second tap re-unlocks it
     * without any actual authentication.
     */
    fun snapToGoneForUnlockedPowerLaunchGesture(
        loggingReason: String,
        hideOverlays: HideOverlayCommand = HideOverlayCommand.HideAll,
        keyguardState: KeyguardState? = null,
    )

    /**
     * Requests a scene change to the given scene.
     *
     * The change is instantaneous and not animated; it will be observable in the next frame and
     * there will be no transition animation.
     *
     * If [keyguardState] is provided, we'll notify KeyguardTransitionRepository to transition to
     * that state as part of this scene change.
     *
     * Override the [hideOverlays] to avoid hiding any overlays or to specify which ones should be
     * hidden.
     */
    fun snapToScene(
        toScene: SceneKey,
        loggingReason: String,
        hideOverlays: HideOverlayCommand = HideOverlayCommand.HideAll,
        keyguardState: KeyguardState? = null,
    )

    /** Jvm overloads version of [snapToScene]. */
    fun snapToScene(toScene: SceneKey, loggingReason: String) {
        snapToScene(toScene, loggingReason, HideOverlayCommand.HideAll, null)
    }

    /**
     * Request to show [overlay] so that it animates in from [currentScene] and ends up being
     * visible on screen.
     *
     * After this returns, this overlay will be included in [currentOverlays]. This does nothing if
     * [overlay] is already shown.
     *
     * @param overlay The overlay to be shown
     * @param loggingReason The reason why the transition is requested, for logging purposes
     * @param transitionKey The transition key for this animated transition
     */
    fun showOverlay(
        overlay: OverlayKey,
        loggingReason: String,
        transitionKey: TransitionKey? = null,
    )

    /** Jvm overloads version of [showOverlay]. */
    fun showOverlay(overlay: OverlayKey, loggingReason: String) {
        showOverlay(overlay, loggingReason, null)
    }

    /**
     * Request to hide [overlay] so that it animates out to [currentScene] and ends up *not* being
     * visible on screen.
     *
     * After this returns, this overlay will not be included in [currentOverlays]. This does nothing
     * if [overlay] is already hidden.
     *
     * @param overlay The overlay to be hidden
     * @param loggingReason The reason why the transition is requested, for logging purposes
     * @param transitionKey The transition key for this animated transition
     */
    fun hideOverlay(
        overlay: OverlayKey,
        loggingReason: String,
        transitionKey: TransitionKey? = null,
    )

    /** Jvm overloads version of [hideOverlay]. */
    fun hideOverlay(overlay: OverlayKey, loggingReason: String) {
        hideOverlay(overlay, loggingReason, null)
    }

    /**
     * Instantly shows [overlay].
     *
     * The change is instantaneous and not animated; it will be observable in the next frame and
     * there will be no transition animation.
     */
    fun instantlyShowOverlay(overlay: OverlayKey, loggingReason: String)

    /**
     * Instantly hides [overlay].
     *
     * The change is instantaneous and not animated; it will be observable in the next frame and
     * there will be no transition animation.
     */
    fun instantlyHideOverlay(overlay: OverlayKey, loggingReason: String)

    /**
     * Replace [from] by [to] so that [from] ends up not being visible on screen and [to] ends up
     * being visible.
     *
     * This throws if [from] is not currently shown or if [to] is already shown.
     *
     * @param from The overlay to be hidden, if any
     * @param to The overlay to be shown, if any
     * @param loggingReason The reason why the transition is requested, for logging purposes
     * @param transitionKey The transition key for this animated transition
     */
    fun replaceOverlay(
        from: OverlayKey,
        to: OverlayKey,
        loggingReason: String,
        transitionKey: TransitionKey? = null,
    )

    /** Jvm overloads version of [replaceOverlay]. */
    fun replaceOverlay(from: OverlayKey, to: OverlayKey, loggingReason: String) {
        replaceOverlay(from, to, loggingReason, null)
    }

    /**
     * Synchronously handles the given [event], updating snapshot-backed states as needed.
     *
     * Once this call returns, it's guaranteed that [isVisible] will have the correct value, given
     * the event.
     */
    fun handleEvent(event: Event)

    fun dump(printWriter: PrintWriter)

    /**
     * Notifies that a scene container user interaction has begun.
     *
     * This is a user interaction that originates within the Composable hierarchy of the scene
     * container.
     */
    fun onSceneContainerUserInputStarted()

    /**
     * Notifies that a remote user interaction has begun.
     *
     * This is a user interaction that originates outside of the UI of the scene container and
     * possibly outside of the System UI process itself.
     *
     * As an example, consider the dragging that can happen in the launcher that expands the shade.
     * This is a user interaction that begins remotely (as it starts in the launcher process) and is
     * then rerouted by window manager to System UI. While the user interaction definitely continues
     * within the System UI process and code, it also originates remotely.
     */
    fun onRemoteUserInputStarted(loggingReason: String)

    /**
     * Notifies that the current user interaction (internally or remotely started, see
     * [onSceneContainerUserInputStarted] and [onRemoteUserInputStarted]) has finished.
     */
    fun onUserInputFinished()

    /** Called when SceneContainer has currently composed [scene] with TransitionState.Idle. */
    fun onIdleSceneEnteredComposition(scene: SceneKey)

    /**
     * Called when SceneContainer has re-composed, and previously it was showing [scene] with
     * TransitionState.Idle - this means that [scene] (at least in its idle state) has exited
     * composition.
     */
    fun onIdleSceneExitedComposition(scene: SceneKey)

    fun startTransitionImmediately(transition: TransitionState.Transition)

    /**
     * Notifies that a transition animation has started.
     *
     * The scene container will remain visible while any transition animation is running within it.
     */
    fun onTransitionAnimationStart()

    /**
     * Notifies that a transition animation has ended.
     *
     * The scene container will remain visible while any transition animation is running within it.
     */
    fun onTransitionAnimationEnd()

    /**
     * Notifies that a transition animation has been canceled.
     *
     * The scene container will remain visible while any transition animation is running within it.
     */
    fun onTransitionAnimationCancelled()

    sealed interface HideOverlayCommand {
        data object HideAll : HideOverlayCommand

        data object HideNone : HideOverlayCommand

        class HideSome(val overlays: List<OverlayKey>) : HideOverlayCommand {
            constructor(overlay: OverlayKey) : this(listOf(overlay))
        }
    }

    /**
     * Defines interface for classes that represents events that are of interest to the scene
     * framework.
     */
    sealed interface Event {
        /** User input has started, directly on the UI of the scene container. */
        data object SceneContainerUserInputStart : Event

        /**
         * User input has started, outside the UI of the scene container or even in another process.
         */
        data class RemoteUserInputStart(val loggingReason: String) : Event

        /** User input (native or remote) has finished. */
        data object UserInputEnd : Event

        /** A transition animation (for example, to show an activity) has started. */
        data object TransitionAnimationStart : Event

        /** A transition animation (for example, to show an activity) has ended. */
        data object TransitionAnimationEnd : Event

        /** A transition animation (for example, to show an activity) has been canceled. */
        data object TransitionAnimationCancel : Event

        /** A change to the device provisioning state (setup wizard started or finished). */
        data class DeviceProvisioningChange(val isDeviceProvisioned: Boolean) : Event

        /** The scene [scene] has entered the composition with TransitionState.Idle . */
        data class IdleSceneEnteredComposition(val scene: SceneKey) : Event

        /** The scene [scene] with TransitionState.Idle has exited the composition. */
        data class IdleSceneExitedComposition(val scene: SceneKey) : Event

        /** The device has become locked or unlocked. */
        data class DeviceUnlockChange(val isDeviceUnlocked: Boolean) : Event

        /**
         * A heads-up notification (is either visible or not). It's considered visible while
         * animating away.
         */
        data class HeadsUpNotificationVisibilityChange(val isVisible: Boolean) : Event

        /** The alternate bouncer has become visible or invisible. */
        data class AlternateBouncerVisibilityChange(val isVisible: Boolean) : Event

        /** The surface behind System UI has begun or stopped animating. */
        data class SurfaceBehindAnimationChange(val isAnimating: Boolean) : Event
    }
}
