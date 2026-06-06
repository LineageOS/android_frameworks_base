# Shell Hierarchy & Modes

The container hierarchy is a reflection of the WM hierarchy in Core with the addition of Shell-only
containers together, and serves as the source of truth for the state of these containers for 
consumption by other Shell features.

It is designed to decouple the state tracking (hierarchy) from the behavior (modes & states), whose
interfaces are intended to provide consistent callbacks for a variety of event signals that features
need (primarily those driven by transitions).

---

## Core Components

### 1. Container Hierarchy
- **Source file**: [ContainerHierarchy.kt](/libs/WindowManager/Shell/src/com/android/wm/shell/hierarchy/ContainerHierarchy.kt)
- **Role**: Stores all active containers.
- **Description**: It closely maps to the core `WindowManager` & `SurfaceFlinger` hierarchy. Children 
are listed in z-order from bottom to top.
- **Capabilities**: Provides access to the root `Container`, and convenience methods like
`getContainer()`, `getDisplay()`, `getTask()`, etc. 
See [HierarchyUtils.kt](/libs/WindowManager/Shell/src/com/android/wm/shell/hierarchy/utils/HierarchyUtils.kt)
for more helper functions to manipulate & query the hierarchy.

### 2. Container
- **Source file**: [Container.kt](/libs/WindowManager/Shell/src/com/android/wm/shell/hierarchy/containers/Container.kt)
- **Role**: Represents a container or node in the hierarchy.
- **Key Properties**:
  - `token`: A unique stable identifier for the container in both the Core & shell-side hierarchies. 
  Can be used with `WindowContainerTransactions` to request changes to window containers.
  - `props`: Holds container-type-specific properties (eg. `taskId` or `displayId`) in addition to
  more general container properties (like `bounds`, `windowing mode`, `config`, `alwaysOnTop`, etc).
  - `mode`: The active [Mode](/libs/WindowManager/Shell/src/com/android/wm/shell/hierarchy/modes/Mode.kt)
  that manages and provides WM policy for that container.
  - `state`: The [PresentationState](/libs/WindowManager/Shell/src/com/android/wm/shell/hierarchy/modes/PresentationState.kt)
  that the container is currently in, which determines the layout & other UX for the container.

### 3. Mode
- **Source**: [Mode.kt](/libs/WindowManager/Shell/src/com/android/wm/shell/hierarchy/modes/Mode.kt)
- **Role**: Encapsulates the WM policy for a part of the hierarchy, and bookkeeping for a windowing 
feature.
- **Key Methods**:
  - `onDisplayAdded` / `onDisplayRemoved`: Pre-setup or teardown for this windowing feature (eg.
  to prepare/cleanup per-display roots).
  - `containersChanged` / `containersRemoved`: Invoked whenever containers are added, changed, or
  removed from the part of the hierarchy this mode manages. The mode can use the notified
  `HierarchySnapshot` to determine what has changed from the latest update.
  - `getDefaultState()`: Returns the default `PresentationState` assigned to containers in this mode

### 4. PresentationState
- **Source**: [PresentationState.kt](/libs/WindowManager/Shell/src/com/android/wm/shell/hierarchy/modes/PresentationState.kt)
- **Role**: Manages the layout, presentation, and animations of targeted containers.
- **Types**:
  - **Mode-Default**: The standard presentation for a given mode. These are not request-able, they
  are implicitly assigned to containers in a `Mode` if the containers have no specified global state,
  and only affect containers within a `Mode`.
  - **Global**: These are request-able presentation states (eg. peeking, overview, etc) that can
  affect containers across multiple modes.
- **Key Methods**:
  - `containersChanged` / `containersRemoved`: Invoked whenever containers are added, changed, or
  removed from this state. Primarily for updating internal layouts.
  - `planTransition`: Define animations to run for changes to containers in this state.

---

## Mode & PresentationState Flows

The [HierarchyUpdater](/libs/WindowManager/Shell/src/com/android/wm/shell/hierarchy/updates/HierarchyUpdater.kt)
is primarily responsible for driving updates to the `ContainerHierarchy` and notifying `Modes` and
`PresentationStates` when changes in the system happen. When the changes are initiated from 
transitions, then the updater ensures that all callbacks are also synchronized with the same change.

When a transition happens, it evaluates updates in a specific sequence as two separate parts, the
update phase and the animation phase.

### Update Phase (always happens):
```
[New transition w/ changes]
  --> [Update ContainerHierarchy]
  --> [Compute new HierarchySnapshot]
  --> [State.detachForTransition]
  --> [State.containersRemoved Exits]
  --> [Mode.containersRemoved Exits]
  --> [State.onDisplayRemoved]
  --> [Mode.onDisplayRemoved]
  --> [Mode.onDisplayAdded]
  --> [State.onDisplayAdded]
  --> [Mode.containersChanged Entries]
  --> [State.containersChanged Entries]
  --> [Save computed HierarchySnapshot as last update]
  --> F[Update finished]
```

### Animation Phase (only if no other Transition Planner intercepts the animation):
```
[New transition w/ changes]
  --> [State.planTransition Entries/Changes/Exits]
```