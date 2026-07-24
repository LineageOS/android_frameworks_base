# The Scene Framework

Known internally as "Flexiglass", this framework defines a graph where each node
is a "scene" and each edge between the scenes is a transition. The scenes are
the main components of System UI, on phones these are: the lockscreen, bouncer,
shade, and quick settings panels/views/screens. Each scene is a standalone
experience.

The **main goal** of the framework is to increase code health by applying
[Separation of concerns](https://en.wikipedia.org/wiki/Separation_of_concerns)
over several dimensions:

1. Each scene is a standalone piece of UI; their code doesn't need to concern
   itself with either transition animations or anything in other scenes. This
   frees the developer to be able to focus only on the content of the UI for
   that scene.
2. Transition definitions (which scene leads to which other scene following
   which user action) are pulled out and separated from the content of the UI.
3. Transition animations (the effects that happen alongside the gradual change
   from one scene to another) are also pulled out and separated from the
   content of the UI.

In addition to the above, some of the **secondary goals** are:

4. Make **customization easier**: by separating scenes to standalone pieces, it
   becomes possible for variant owners and OEMs to exclude or replace certain scenes
   or to add brand-new scenes.
5. **Enable modularization**: by separating scenes to standalone pieces, it
   becomes possible to break down System UI into smaller codebases, each one of
   which could be built on its own. Note: this isn't part of the scene framework
   itself but is something that can be done more easily once the scene framework
   is in place.

## Terminology

* **Scene** a collection of UI elements in a layout that, together, make up a
  "screen" or "page" that is as large as the container. Scenes can be
  navigated between / transition to/from. To learn more, please see
  [this section](#Defining-a-scene).
* **Overlay** a special type of scene rendered above (on the z-axis) the current
  scene. One or more overlays can be displayed on top of any scene without replacing the underlying
  scene (for example: the `Bouncer` overlay or Dual Shade overlays).
* **Element** (or "UI element") a single unit of UI within a scene or overlay. One scene or overlay
  can arrange multiple elements within a layout structure.
* **Content View-Model** a view-model providing UI state and UI event-handling logic to render
  and update the UI of a scene or overlay.
* **Action View-Model** a view-model providing mappings between user actions (like swipe
  gestures or back actions) and destination scenes or overlays.
* **Transition** the gradual switching from one scene/overlay to another. There
  are two kinds: [user-driven](#Scene-navigation) and
  [automatic](#Automatic-scene-transitions) scene transitions.
* **Transition animation** the set of UI effects that occurs while/during a
  transition. These can apply to the entire scene or to specific elements in
  the scene. To learn more, please see
  [this section](#Scene-transition-animations).
* **Scene container** (or just "container") the root piece of UI (typically a
  `@Composable` function) that sets up all the scenes, overlays, their transitions, etc.
  To learn more, please see [this section](#Scene-container).
* **Container configuration** (or just "configuration") the collection of
  scenes, overlays, and some added information about the desired behavior of a
  container. To learn more, please see
  [this section](#Scene-container-configuration).

## Enabling the framework

As of the 26Q3 release of Android, the scene framework is enabled by default. That said, it's still possible to disable its feature flag to return the system to the legacy version of System UI but this isn't recommended because we intend to delete that code in the 27Q1 release.

In code, `SceneContainerFlag.isEnabled` in
[`SceneContainerFlag.kt`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/src/com/android/systemui/scene/shared/flag/SceneContainerFlag.kt)
is used to gate framework logic.

### Disabling the framework

To **disable** the framework, turn off the main aconfig flag:

```console
$ adb shell aflags unset com.android.systemui.scene_container --immediate
```

### Enabling the framework

If disabled, to re-enable the main **aconfig flag**:

1. Enable the main **aconfig flag**:
   ```console
   $ adb shell aflags enable com.android.systemui.scene_container --immediate
   ```
2. **Restart** System UI:
   ```console
   $ adb shell am crash com.android.systemui
   ```
3. **Check** whether the framework is enabled via dumpsys:
   ```console
   $ adb shell dumpsys activity service com.android.systemui/.SystemUIService SceneContainerStartable | grep isEnabled
   ```

### Checking logcat output

Look for log statements from the framework or enable verbose buffer logging:

```console
$ adb shell cmd statusbar echo -b SceneFramework:verbose
$ adb logcat -s SceneFramework
```

### Writing unit tests

To control the framework state in unit tests:
* Use `@EnableSceneContainer` on test methods or classes that require the Scene Framework to be enabled.
* Use `@DisableSceneContainer` on test methods testing legacy code paths that are bypassed when the Scene Framework is enabled.

## Defining a scene or overlay

By default, the framework ships with fully functional scenes enumerated in
[`Scenes.kt`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/src/com/android/systemui/scene/shared/model/Scenes.kt)
and overlays enumerated in
[`Overlays.kt`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/src/com/android/systemui/scene/shared/model/Overlays.kt).
Should a variant owner or OEM want to replace or add a new scene or overlay, they can do so by defining their own.

Each scene or overlay provides a top-level `@Composable` function declaring its UI and usually (not a requirement) relies on two separate view-models:
1. **Content View-Model**: Provides all state needed to keep the scene UI up to date and logic to handle user input and events.
2. **User Actions View-Model**: Provides a mapping between user actions (like swiping or back gesture) and destination scenes or overlays.

Each scene is defined as an implementation of the
[`Scene`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/compose/features/src/com/android/systemui/scene/ui/composable/Scene.kt)
interface, which has three parts:

1. The `key` property returns the
   [`SceneKey`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/src/com/android/systemui/scene/shared/model/Scenes.kt)
   that uniquely identifies that scene.
2. The `userActions` `Flow` returns the (potentially ever-changing) set of navigation edges to other
   content or overlays, based on user actions (see
   [the Scene navigation](#Scene-navigation) section for more).
3. The `Content` function which uses
   [Jetpack Compose](https://developer.android.com/jetpack/compose) to declare the UI itself.
   This is the UI "at rest", e.g. once there is no transition between any two scenes.

The Scene Framework has other ways to define how the content of your UI changes with and throughout
a transition. To learn more please see the
[Scene transition animations](#Scene-transition-animations) section.

For example:

```kotlin
@SysUISingleton class YourScene @Inject constructor( /* your dependencies here */ ) : Scene {
    override val key = SceneKey.YourScene

    override val userActions: StateFlow<Map<UserAction, UserActionResult>> =
        MutableStateFlow<Map<UserAction, UserActionResult>>(
            mapOf(
                // This is where scene navigation is defined, more on that below.
            )
        ).asStateFlow()

    @Composable
    override fun SceneScope.Content(
        modifier: Modifier,
    ) {
        // This is where the UI is defined using Jetpack Compose.
    }
}
```

### Injecting scenes

Scenes are injected into the Dagger dependency graph from the
[`SceneModule`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/compose/facade/enabled/src/com/android/systemui/scene/ui/composable/SceneModule.kt;l=35-50;drc=564f233d5b597aedf06961c76e582464eebe8ba6).

## Scene navigation

As seen above, each scene is responsible for providing an observable `Flow` of a
`Map` that connects `UserAction` (for example: swipe down, swipe up, back
button/gesture, etc.) keys to `SceneModel` destinations. This is how the scene
navigation graph is defined.

NOTE: this controls *only* user-input based navigation. To learn about the other type of scene
navigation, please see the [Automatic scene transitions](#Automatic-scene-transitions) section.

Because this is a `Flow`, scene implementations should feel free to emit new
values over time. For example, the `Lockscreen` scene ties the "swipe up" user
action to go to the `Bouncer` scene if the device is still locked or to go to
the `Gone` scene if the device is unlocked, allowing the user to dismiss the
lockscreen UI when not locked.

## Scene transition animations

The Scene Framework separates transition animations from content UI declaration
by placing the definition of the former in a different location. This way,
there's no longer a need to contaminate the content UI declaration with
animation logic, a practice that becomes unscalable over time.

Under the hood, the Scene Framework uses
[`SceneTransitionLayout`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/compose/scene/src/com/android/compose/animation/scene/SceneTransitionLayout.kt),
a `@Composable` function designed with scene graph and transitions in mind. In
fact, the Scene Framework is merely a shallow wrapper around
`SceneTransitionLayout`.

The `SceneTransitionLayout` API requires the transitions to be passed-in separately from the scenes
themselves. In System UI, the transitions can be found in
[`SceneContainerTransitions`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/compose/features/src/com/android/systemui/scene/ui/composable/SceneContainerTransitions.kt).
As you can see, each possible scene-to-scene transition has its own builder, here's one example:

```kotlin
fun TransitionBuilder.lockscreenToShadeTransition() {
    spec = tween(durationMillis = 500)

    punchHole(Shade.Elements.QuickSettings, bounds = Shade.Elements.Scrim, Shade.Shapes.Scrim)
    translate(Shade.Elements.Scrim, Edge.Top, startsOutsideLayoutBounds = false)
    fractionRange(end = 0.5f) {
        fade(Shade.Elements.ScrimBackground)
        translate(
            QuickSettings.Elements.CollapsedGrid,
            Edge.Top,
            startsOutsideLayoutBounds = false,
        )
    }
    fractionRange(start = 0.5f) { fade(Notifications.Elements.Notifications) }
}
```

Going through the example code:

* The `spec` is the animation that should be invoked, in the example above, we use a `tween`
  animation with a duration of 500 milliseconds
* Then there's a series of function calls: `punchHole` applies a clip mask to the `Scrim`
  element in the destination scene (in this case it's the `Shade` scene) which has the
  position and size determined by the `bounds` parameter and the shape passed into the `shape`
  parameter. This lets the `Lockscreen` scene render "through" the `Shade` scene
* The `translate` call shifts the `Scrim` element to/from the `Top` edge of the scene container
* The first `fractionRange` wrapper tells the system to apply its contained functions
  only during the first half of the transition. Inside of it, we see a `fade` of
  the `ScrimBackground` element and a `translate` of the `CollpasedGrid` element
  to/from the `Top` edge
* The second `fractionRange` only starts at the second half of the transition (e.g. when
  the previous one ends) and applies a `fade` on the `Notifications` element

You can find the actual documentation for this API
[here](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/compose/scene/src/com/android/compose/animation/scene/TransitionDsl.kt).

### Tagging elements

As demonstrated above, elements within a scene can be addressed from transition
definitions. In order to "tag" an element with a specific `ElementKey`, the
[`element` modifier](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/compose/scene/src/com/android/compose/animation/scene/SceneTransitionLayout.kt)
must be used on the composable that declared that element's UI:

```kotlin
Text(
    text = "Some text",
    modifier = Modifier.element(MyElements.SomeText),
)
```

In addition to the ability to refer to a tagged element in transition
definitions, if the same `ElementKey` is used for one element in the current
scene and another element in the destination scene, the element is considered to
be a **shared element**. As such, the framework automatically translates and
scales the bounds of the shared element from its current bounds in the source
scene to its final bounds in the destination scene.

## Scene container

To set up a scene framework instance, a scene container must be declared. This
is the root of an entire scene graph that puts together the scenes, overlays, their
transitions, and the configuration. The container is then added to a parent
`@Composable` or `View` so it can be displayed.

The default scene container in System UI is defined in
[`SceneContainer.kt`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/compose/features/src/com/android/systemui/scene/ui/composable/SceneContainer.kt)
and driven by [`SceneContainerViewModel`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/src/com/android/systemui/scene/ui/viewmodel/SceneContainerViewModel.kt).

### Scene container configuration

The `SceneContainer` function is passed parameters including its view-model and the configured set of scenes and overlays. The exact details of what gets passed in depend on the
[`SceneContainerConfig` object](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/src/com/android/systemui/scene/shared/model/SceneContainerConfig.kt)
which is injected into the Dagger dependency graph.

## Automatic scene transitions

The scene framework supports the ability for scenes to change automatically
based on device state or events other than direct user input. For example: when
the device is locked, there's an automatic scene transition to the `Lockscreen`
scene.

This logic is contained within the
[`SceneContainerStartable`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/src/com/android/systemui/scene/domain/startable/SceneContainerStartable.kt)
class.

## Side effects

Similarly to [the above](#Automatic-scene-transitions), the
`SceneContainerStartable` also handles side effects by updating other parts of
the System UI codebase whenever internal scene framework state changes. As an
example: the visibility of the `View` that contains our
[scene container](#Scene-container) is updated every time there's a transition
to or from the `Gone` scene.

## Observing scene transition state

There are a couple of ways to observe the transition state:

1.  [Easiest] Using the `SceneScope` of the scene container, simply use the
    `animateSharedXAsState` API, the full list is
    [here](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/compose/scene/src/com/android/compose/animation/scene/AnimateSharedAsState.kt).
2.  [Harder] If outside the `SceneScope` of the scene container, observe
    [`SceneInteractor.transitionState`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/src/com/android/systemui/scene/domain/interactor/SceneInteractor.kt;l=88;drc=af57d5e49431c6728e7cf192bada88e0541ebf0c).

## Dependency Injection

The entire framework is provided into the Dagger dependency graph from the
top-level Dagger module at
[`SceneContainerFrameworkModule`](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/src/com/android/systemui/scene/SceneContainerFrameworkModule.kt)
this puts together the scenes from `SceneModule`, the configuration from
`SceneContainerConfigModule`, and the startable from
`SceneContainerStartableModule`.

## Integration Notes

### Relationship to Jetpack Compose

The scene framework depends on Jetpack Compose; therefore, compiling System UI with
Jetpack Compose is required. However, because Jetpack Compose and Android Views
[interoperate](https://developer.android.com/jetpack/compose/migrate/interoperability-apis/views-in-compose),
the UI in each scene doesn't necessarily need to be a pure hierarchy of `@Composable`
functions; instead, it's acceptable to use an `AndroidView` somewhere in the
hierarchy of composable functions to include a `View` or `ViewGroup` subtree.

#### Interoperability with Views

The scene framework comes with built-in functionality to animate the entire scene and/or
elements within the scene in-tandem with the actual scene transition progress.

For example, as the user drags their finger down from the top of the lockscreen,
the shade scene becomes visible and gradually expands, the amount of expansion tracks
the movement of the finger.

That feature of the framework uses a custom `element(ElementKey)` Jetpack Compose
`Modifier` to refer to elements within a scene.
The transition builders then use the same `ElementKey` objects to refer to those elements
and describe how they animate in-tandem with scene transitions. Because this is a
Jetpack Compose `Modifier`, it means that, in order for an element in a scene to be
animated automatically by the framework, that element must be nested within a pure
`@Composable` hierarchy. The element itself is allowed to be a classic Android `View`
(nested within a Jetpack Compose `AndroidView`) but all ancestors must be `@Composable`
functions.

### Notifications

As of January 2024, the integration of notifications and heads-up notifications (HUNs)
into the scene framework follows an unusual pattern. We chose this pattern due to migration
risk and performance concerns but will eventually replace it with the more common element
placement pattern that all other elements are following.

The special pattern for notifications is that, instead of the notification list
(`NotificationStackScrollLayout` or "NSSL", which also displays HUNs) being placed in the element
hierarchy within the scenes that display notifications, the NSSL (which continues to be an Android View)
"floats" above the scene container, rendering on top of everything. This is very similar to
how NSSL is integrated with the legacy shade, prior to the scene framework.

In order to render the NSSL as if it's part of the organic hierarchy of elements within its
scenes, we control the NSSL's self-imposed effective bounds (e.g. position offsets, clip path,
size) from `@Composable` elements within the normal scene hierarchy. These special
"placeholder" elements can be found
[here](https://cs.android.com/android/platform/superproject/main/+/main:frameworks/base/packages/SystemUI/compose/features/src/com/android/systemui/notifications/ui/composable/Notifications.kt).
