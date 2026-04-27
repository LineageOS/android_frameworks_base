# Mode & Presentation States

## The role of a Mode vs. Presentation State
Windowing features using this infrastructure can usually be defined by two parts:
* **`Mode`s:** Manages the bookkeeping & policy of window **containers** belonging to the feature
(eg. tracking which containers are in which side of Splitscreen, or on which virtual desk in Desktop
and notifying WM of the bounds & other app-affecting properties).
* **`PresentationState`s:** Manages the placement & animation of container's **surfaces** across
different representations of the container (eg. in Splitscreen, homescreen peeking, overview, etc).

Each `Container` may be in one `Mode` and one `PresentationState` at any moment (either the mode's
default state, or another global state).


## Mode roots
Windowing features are expected to work across multiple displays, so the same feature needs to apply
the same policy (eg. always-on-top for PIP) to relevant containers in different parts of the 
`ContainerHierarchy`. 

To apply this at a per-display level, `Mode`s can hook into the display lifecycle callbacks to 
create **root tasks** that it can set policy (via `WindowContainerTransaction`) on which will be 
inherited by descendant tasks that move into, and out of, the mode.

#### Example: Per-Display Setup
```kotlin
class MyCustomMode : Mode {
    private val perDisplayRoots = mutableMapOf<Int, Container>()

    override fun onDisplayAdded(displayId: Int, displayContainer: Container) {
        // Initialize per-display roots or state when a new display is added
        // This allows you to isolate feature state per display.
        val params = TaskCreationParams.Builder()
            .setName("ModeRoot")
            .setDisplayId(displayId)
            .setWindowingMode(WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW)
            .build()
        perDisplayRoots[displayId] = hierarchy.update.createTask(params, /* mode= */ this)
    }

    override fun onDisplayRemoved(displayId: Int, displayContainer: Container) {
        // Clean up when the display is removed
        val root = perDisplayRoots.remove(displayId)
        hierarchy.update.removeTask(root)
    }
}
```


## Responding to Hierarchy Changes
`Mode`s will be notified whenever descendant containers (eg. root of leaf tasks) are added, 
modified, or removed from the mode's root containers.  In addition, it will also be notified of 
changes to ancestor containers (eg. the display or hierarchy root). 

Generally, Modes should attempt to rely only on the properties on each root (ie. compute layout
from the mode root bounds on each display) - this ensures the most flexibility if the roots ever 
move in the hierarchy. But some global states (ie. device locked, or fold state) may affect how 
Modes behave as well. 

Changes come through two methods, `containersRemoved` and `containersChanged` and the 
`HierarchySnapshot` provided in both calls can be used to inspect what actually changed in both 
the ancestors and descendants.

#### Example: Handling Child and Ancestor Changes
```kotlin
class MyCustomMode : Mode {
    override fun containersChanged(
        updateContext: UpdateContext,
        enteringContainers: List<Container>,
        changedContainers: List<Container>,
        globalStateChanged: Boolean,
        snapshot: HierarchySnapshot,
    ) {
        // Break down the input by mode root 
        val modeContainers = (enteringContainers + changedContainers)
            .groupBy { HierarchyUtils.getModeContainer(it) }
            .keys
            .filterNotNull()
        for (modeContainer in modeContainers) {
            // Update internal state for entering & changing containers in this root
        }
        
        if (globalStateChanged) {
            // Check hierarchy for ancestor container's state changes that this mode depends on, and
            // update internal state if necessary
        }
    }
    
    override fun containersRemoved(
        updateContext: UpdateContext,
        leavingContainers: List<Container>,
        removedContainers: List<Container>,
        snapshot: HierarchySnapshot,
    ) {
        // Break down the input by mode root 
        val modeContainers = leavingContainers
            .groupBy { HierarchyUtils.getModeContainer(it) }
            .keys
            .filterNotNull()
        for (modeContainer in modeContainers) {
            // Update internal state for leaving containers
        }
    }
}
```

## Decoupling layout calculations

It is recommended for windowing features to have a separate component for computing the layout of
containers in the `Mode` given the necessary parameters (ie. root container bounds + children -> 
bounds for each child). This ensures that this layout component can be used in an idempotent way to
calculate the properties needed to update containers (making it easier to test), and also for easier
use when calculating target states for transitions in the `PresentationState`.


## Surface ownership
Each `Container` in the hierarchy is generally associated with a `SurfaceControl` which may be 
created by either WM Core or internally in the Shell. This surface may be manipulated by the 
`PresentationState` of a mode (eg. the resting-state transform of the surface) or by an animation
on the surface (eg. as it is transitioning to a new state, or changing within a state).

Regardless of how it is animated, the surface is only allowed to be manipulated by one single
entity at a time, and this is generally driven by the transition system. Whenever something else 
needs to manipulate the surface of a container, it needs to notify the transition system so that we
can notify any previous manipulators to "detach" from the container.

#### Example: Detaching from a resting-state
```kotlin
class MyCustomPresentationState : PresentationState {
    fun detachForTransition(container: Container): WindowAnimationState {
        return WindowAnimationState().apply {
            bounds = lastSetSurfaceBounds
            alpha = lastSetSurfaceAlpha
            // etc.
        }
    }
}
```

If there was an ongoing animation on the container, the playing `ITransitionAnimation` will instead
be notified to detach:
#### Example: Detaching from an animating-state
```kotlin
class MyAnimation : ITransitionAnimation {
    fun detach(
        containers: List<WindowContainerToken>, 
        startT: SurfaceControl.Transaction
    ) : DetachResult {
        val states = mutableListOf<WindowAnimationState>()
        for (container in containers) {
            states.add(WindowAnimationState().apply {
                bounds = lastSetSurfaceBounds
                alpha = lastSetSurfaceAlpha
                // etc.
            })
        }
        return DetachResult(states)
    }
}
```

## Surface transitions
The `PresentationState` is responsible for resolving which animations to play when a changes that
affects the state's containers occurs. This is done via the `planTransition()` call which only 
happens after all the modes & states are notified (and may not be called if a higher-priority 
transition planner intercepts the animation on behalf of this state).

#### Example: Transitions
```kotlin
class MyCustomPresentationState : PresentationState {
    override fun containersChanged(
        enteringContainers: List<Container>,
        changedContainers: List<Container>,
    ) {
        // Update internal state only if necessary (generally only needed for global presentation 
        // states)
    }
    
    override fun containersRemoved(
        leavingContainers: List<Container>,
        removedContainers: List<Container>,
    ) {
        // Update internal state only if necessary (generally only needed for global presentation 
        // states)
    }

    fun planTransition(
        enteringContainers: List<Container>,
        changedContainers: List<Container>,
        animationPlan: AnimationPlan
    ) {
        // Create an animation for entering containers
        val enterAnim = EnterAnimation(enterContainers)
        for (container in enterContainers) {
            animationPlan.setAnimation(container.token, enterAnim) 
        }
        // etc.
    }
}
```


## Changing Modes or States
There will likely be user-facing UI that will be used to trigger changes to modes and states (eg. 
via an app handle, or a hotkey), but for development purposes you can also trigger changes via adb
shell commands.

You can see which Modes and Presentation States are available:
```bash
# Dump available modes and their actions
adb shell wm shell hierarchy modes
# Dump available states 
adb shell wm shell hierarchy states
```
And can triggering these actions as well:
```bash
# Trigger an action on a specific mode
adb shell wm shell hierarchy mode <mode_name> <action_name> [args...]
# Trigger entering a state with the focused task, or exiting the state
adb shell wm shell hierarchy state [enter|exit]
```
Filtering for `ShellModes` logcat tags as you make the above command will show the flow of events &
calls to each `Mode` and `State` as well. 
