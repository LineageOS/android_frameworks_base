# Move UDFPS Window to a Dedicated UI Thread

**Bug:** [b/505275270](https://b.corp.google.com/issues/505275270)
**Author:** nicomazz@
**Status:** DRAFT
**Last Updated:** 2026-04-29

---

## Problem Statement

The UDFPS (Under-Display Fingerprint Sensor) overlay window is currently added and
removed on SystemUI's **main thread**. During the
`KEYGUARD_TRANSITION_AOD_TO_LOCKSCREEN` animation, the `WindowManager.addView()`
call for the UDFPS touch overlay blocks for **~30ms** and the `removeView()` call
blocks for **~12ms**. This happens synchronously at the beginning of the
transition, causing significant jank — **most field traces show this issue**.

The root cause is that `windowManager.addView()` / `removeView()` are synchronous
IPC calls to WindowManagerService. Furthermore, this happens during a power state
change (e.g. from AOD), where SurfaceFlinger can't exchange buffers and keeps a lock.
This results in long dequeue buffers and lock contention. When these happen on the
main thread during an animation, they directly steal frame budget and cause dropped frames.

### Trace Evidence

- Window addition: **~30ms** on main thread
- Window removal: **~12ms** on main thread
- Both occur during the start of `KEYGUARD_TRANSITION_AOD_TO_LOCKSCREEN`
- Visible in the `UdfpsAddView` trace slice
- See [b/505275270](https://b.corp.google.com/issues/505275270) for all evidence, traces, and further details.

![Trace from b/505275270 (Placeholder)](trace_placeholder.png)

---

## Current Architecture

### Key Classes and Their Roles

| Class                        | Role                                           | Thread                  |
|------------------------------|------------------------------------------------|-------------------------|
| [UdfpsController][ctrl]      | Central controller: FP events, show/hide, touch | Main (`assertIsMainThread()`) |
| [UdfpsControllerOverlay][ov] | Window mgmt: `addView`/`removeView` (`@UiThread`) | Main                    |
| [UdfpsOverlayInteractor][oi] | Business logic: touch forwarding, `shouldHandleTouches` | App scope (main)        |
| `UdfpsTouchOverlay`          | View added to `WindowManager`                  | Main (view hierarchy)   |

[ctrl]: file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/biometrics/UdfpsController.java
[ov]: file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/biometrics/UdfpsControllerOverlay.kt
[oi]: file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/biometrics/domain/interactor/UdfpsOverlayInteractor.kt

### Call Flow (Show Overlay)

```
FingerprintService (binder thread)
  → IUdfpsOverlayController.Stub.showUdfpsOverlay()
    → mFgExecutor.execute() [post to main thread]
      → UdfpsController.showUdfpsOverlay()        [asserts main thread]
        → UdfpsControllerOverlay.show()            [@UiThread]
          → inflater.inflate(R.layout.udfps_touch_overlay)
          → addViewNowOrLater()
            → windowManager.addView()              [BLOCKING ~30ms IPC]
```

### Call Flow (Hide Overlay)

```
FingerprintService (binder thread)
  → IUdfpsOverlayController.Stub.hideUdfpsOverlay()
    → mFgExecutor.execute() [post to main thread]
      → UdfpsController.hideUdfpsOverlay()         [asserts main thread]
        → UdfpsControllerOverlay.hide()            [@UiThread]
          → windowManager.removeView()             [BLOCKING ~12ms IPC]
```

### Thread Safety Status Quo

**Currently, the UDFPS code is NOT thread-safe.** It assumes single-threaded
(main thread) access throughout:

1. **`UdfpsController`** has multiple `mExecution.assertIsMainThread()` calls in
   key methods: [`showUdfpsOverlay`](file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/biometrics/UdfpsController.java#L845),
   [`hideUdfpsOverlay`](file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/biometrics/UdfpsController.java#L877),
   [`onFingerDown`](file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/biometrics/UdfpsController.java#L1077),
   [`onFingerUp`](file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/biometrics/UdfpsController.java#L1153).

2. **Shared mutable state in `UdfpsController`** (all unsynchronized):
   - `mOverlay` — the current overlay reference, checked and mutated on main thread
   - `mOnFingerDown`, `mActivePointerId`, `mAcquiredReceived` — touch state
   - `mIsAodInterruptActive`, `mCancelAodFingerUpAction` — AOD state
   - `mCallbacks` — HashSet of callbacks, iterated and mutated on main thread

3. **`UdfpsControllerOverlay`** is annotated `@UiThread` and has:
   - `overlayTouchView` — the view reference
   - `addViewRunnable` — pending add deferred until wakeup
   - Coroutine `Job` for listening to keyguard state transitions

4. **`UdfpsOverlayInteractor`** uses `MutableStateFlow` (thread-safe for reads/writes)
   but calls `FingerprintManager.setIgnoreDisplayTouches()` which involves binder IPC.

5. **Incoming IPC from FingerprintService**: The `IUdfpsOverlayController.Stub`
   callbacks (`showUdfpsOverlay`, `hideUdfpsOverlay`, `onAcquired`) arrive on a
   **binder thread** and are dispatched to the main thread via `mFgExecutor.execute()`.

> [!CAUTION]
> The entire UDFPS code path implicitly assumes single-threaded access.
> Moving window operations off the main thread requires careful isolation —
> we cannot simply post `addView`/`removeView` to a background thread without
> rethinking shared state access patterns.

---

## Proposed Solution

### High-Level Approach

Create a **dedicated `HandlerThread`** (named `"udfps.uithread"`) for UDFPS window
management operations. View inflation, `WindowManager.addView()`, `removeView()`,
and `updateViewLayout()` will all run on this thread.

While it is technically possible to move all UDFPS-related state management, touch
processing, and fingerprint event handling to this new thread, doing so would require
a massive refactoring of key SystemUI components (like `KeyguardUpdateMonitor`,
`FalsingManager`, and `UdfpsOverlayInteractor`) that are deeply tied to the main thread.
Therefore, to minimize risk and focus on the immediate jank issue, only the window
management operations will be moved off the main thread.

This is the same pattern used by [`ScreenDecorations`](file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/ScreenDecorations.java#L341)
which uses a `HandlerThread` for its window operations.

### Architecture Change

![Architecture Change](udfps_architecture_diagram_1777456162643.png)

### Detailed Changes

#### 1. New `udfps.uithread` HandlerThread

Create a dedicated `HandlerThread` for UDFPS window and view ops. Provide its
`Handler` and `Executor` via Dagger:

```kotlin
@Module
object UdfpsThreadModule {
    @Provides
    @SysUISingleton
    @UdfpsUiThread
    fun provideHandler(): Handler {
        val thread = HandlerThread("udfps.uithread")
        thread.start()
        return Handler(thread.looper)
    }

    @Provides
    @UdfpsUiThread
    fun provideExecutor(@UdfpsUiThread handler: Handler): Executor {
        return handler::post
    }
}
```

#### 2. Modify `UdfpsControllerOverlay`

**Files changed:** [`UdfpsControllerOverlay.kt`](file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/biometrics/UdfpsControllerOverlay.kt)

- Accept a `@UdfpsUiThread Handler` in the constructor.
- Move view inflation **and** all `windowManager.addView()`, `removeView()`,
  `updateViewLayout()` calls to execute on `udfps.uithread`.
- Add `assertIsUdfpsUiThread()` assertions at the top of every method that
  touches the view or WindowManager.
- Ensure `overlayTouchView` is only accessed and mutated from the `udfps.uithread`.
  Since no other thread will read it, an `AtomicReference` is not needed.

Key change in `addViewNowOrLater`:

| Before (Main Thread) | After (udfps.uithread) |
| :--- | :--- |
| ```kotlin<br>windowManager.addView(<br>  view,<br>  coreLayoutParams.updateDimensions(animation)<br>)<br>``` | ```kotlin<br>udfpsUiHandler.post {<br>  assertIsUdfpsUiThread()<br>  val view = inflater.inflate(R.layout.udfps_touch_overlay, null, false)<br>  windowManager.addView(view, coreLayoutParams.updateDimensions(animation))<br>  overlayTouchView = view<br>}<br>``` |

#### 3. Modify `UdfpsController`

**Files changed:** [`UdfpsController.java`](file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/biometrics/UdfpsController.java)

- Add `@UdfpsUiThread Handler/Executor` to the constructor.
- Pass it through to `UdfpsControllerOverlay`.
- The `UdfpsOverlayController.Stub` methods currently dispatch to `mFgExecutor`
  (main thread). We will change this to post directly to the `udfps.uithread`
  to bypass the main thread for incoming IPCs, avoiding unnecessary main thread usage.
- `UDFPS_UI_OVERLAY_SHOWN` event is dispatched only after the view is confirmed
  attached (via `onViewAttachedToWindow` callback from `udfps.uithread`). We will
  ensure that notifying listeners remains on the main thread (by posting back to it)
  to preserve existing threading contracts for those listeners.

#### 4. Touch Event Handling (Thread Boundary)

Since both inflation and `addView` happen on `udfps.uithread`, the view's input
events will be dispatched on that thread's Looper (not the main thread). The
`OnTouchListener` must explicitly forward touch events to the main thread for
processing:

```kotlin
setOnTouchListener { v, event ->
    // Copy the event since it may be recycled
    val copy = MotionEvent.obtain(event)
    mainHandler.post {
        onTouch(v, copy)
        copy.recycle()
    }
    true
}
```

This gives clean separation. The exact thread boundary is:
- **`udfps.uithread`:** View lifecycle (`addView`, `removeView`, `updateViewLayout`),
  View inflation, input event reception from the WindowManager, and Coroutine
  collection for `UdfpsTouchOverlayBinder`.
- **Main Thread:** Business logic (Keyguard state, auth state, falsing, listener
  notifications, and biometric prompt logic).

We post touches back to the main thread because things like `FalsingManager` and
`KeyguardUpdateMonitor` are heavily tied to the main thread, and moving them is out
of scope.

#### 4a. `UdfpsTouchOverlayBinder` Coroutine Collection

`UdfpsTouchOverlayBinder` currently collects flows on the `@Application` scope
(main thread). Since the view now lives on `udfps.uithread`, the binder's
coroutine collection should also run on the UDFPS UI thread's dispatcher to
avoid cross-thread view access. Provide a `CoroutineScope` backed by
`udfps.uithread`'s Looper.

#### 5. Callback and State Synchronization

State that needs careful handling at the thread boundary:

| State                      | Current  | Proposed                    | Synchronization                |
|----------------------------|----------|-----------------------------|--------------------------------|
| `overlayTouchView`         | Main     | UDFPS (create & read)       | None needed                    |
| `addViewRunnable`          | Main     | UDFPS thread                | Internal, no sync needed       |
| `isShowing` / `isHiding`   | Main     | Both threads query          | `AtomicBoolean`                |
| `mOverlay`                 | Main     | Main (no change)            | No change needed. This is the `UdfpsControllerOverlay` instance managed by `UdfpsController`. |
| Touch events               | Main     | UDFPS → post to main        | `MotionEvent.obtain()` + post  |
| `setIgnoreDisplayTouches`  | Main     | Main (no change)            | No change needed               |

All methods running on `udfps.uithread` must begin with an
`assertIsUdfpsUiThread()` call to catch threading violations early, mirroring
the existing `mExecution.assertIsMainThread()` pattern in `UdfpsController`.

---

## Risk Assessment

### Risk Level: **MEDIUM-HIGH**

| Risk                           | Impact                          | Mitigation                                   |
|--------------------------------|---------------------------------|----------------------------------------------|
| Touch on wrong thread          | Auth fails, can't unlock        | `MotionEvent.obtain()` copies the event before posting, preventing recycling issues + integration tests |
| Race: show/hide vs touch       | NPE crash or stale overlay      | Keep `mOverlay` on main thread so touch processing and overlay lifecycle state remain synchronized; only WM ops move |
| View lifecycle mismatch / out of order add/remove | Window leak, `removeView` crash | Serialize add/remove on UDFPS thread         |
| `UdfpsDisplayModeProvider` (configures display optical properties) | High Brightness Mode (HBM) not toggled correctly | Keep `enable()`/`disable()` on main thread   |
| FingerprintService IPC timing  | `onUiReady` before view attach  | Wait for attach callback before dispatching  |
| Accessibility listeners        | A11y `ACTION_HOVER_ENTER`/`EXIT` events broken | Register `TouchExplorationStateChangeListener` and hover listeners on correct thread |
| Existing ANR (b/399586011)     | `setHandleTouches` ANR          | Doesn't fix directly; reduces main load      |
| AOD interrupt handling (fingerprint touch while on AOD) | Overlay state race              | Keep on main, only window op defers          |

### What Could Go Wrong

1. **Pointer pilfering from wrong thread.** `pilferPointers()` tells the input
   system to stop sending touch events to other windows (so only the UDFPS
   overlay receives them, preventing accidental lockscreen interactions during
   a fingerprint attempt). Currently
   [`UdfpsController.onTouch`](file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/biometrics/UdfpsController.java#L666)
   calls `mInputManager.pilferPointers()` with the view's `ViewRootImpl` input
   token from the main thread, but touch processing will still be on main.
   - **Mitigation:** The input token is thread-agnostic — `pilferPointers()`
     does not require being called from the view's owning thread. The token
     is obtained from the `ViewRootImpl` and passed as an argument. This should
     already be covered by current tests, but we will verify that pilfering works
     when the view is created on `udfps.uithread` and `pilferPointers` is called from main.

2. **Latency tracker fires on background thread.** The
   [`ACTION_UDFPS_OVERLAY_ATTACHED_AFTER_GOING_TO_SLEEP`](file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/packages/SystemUI/src/com/android/systemui/biometrics/UdfpsController.java#L283)
   metric relies on `onViewAttachedToWindow` callback, which will fire on
   `udfps.uithread`.
   - **Mitigation:** The `LatencyTracker` `onActionStart()` and `onActionEnd()`
     calls are thread-safe and can happen on different threads, so this is
     natively supported and not an issue.

3. **Race between view attach and `UDFPS_UI_OVERLAY_SHOWN` event.** If we fire
   the event before the view is actually attached, the fingerprint HAL may be
   notified by FingerprintService to start scanning before the display mode (such
   as High Brightness Mode) is fully configured. This can lead to the HAL scanning
   an insufficiently illuminated finger, resulting in false rejections.
   - **Mitigation:** Only dispatch `UDFPS_UI_OVERLAY_SHOWN` from the
     `onViewAttachedToWindow` callback (on `udfps.uithread`, posted to main).
     This guarantees the view is attached before the HAL is notified.

4. **Accessibility listener registration.** `TouchExplorationStateChangeListener`
   and hover (`ACTION_HOVER_ENTER`/`EXIT`) listener setup currently happen on main thread.
   - **Mitigation:** Move all listener registration into the `udfps.uithread`
     block that runs after `addView`. The `AccessibilityManager` listener registration
     methods and the `TouchExplorationStateChangeListener` callbacks are thread-safe.
     Add `assertIsUdfpsUiThread()` to confirm.

5. **Theme/resource resolution during off-main inflation.** `LayoutInflater`
   resolves themes and resources from the provided `Context`. Inflating on a
   non-main thread is safe as long as the `Context` is not mutated concurrently.
   - **Mitigation:** Use the same `@Main Context` that is already injected.
     `LayoutInflater.inflate()` is generally safe on background threads (this is
     how `AsyncLayoutInflater` works), provided the thread has a `Looper` (which
     `udfps.uithread` does) and the resulting view is not attached to a different
     thread's view hierarchy.

---

## Scope of Changes

### Files to Modify

| File                             | Change      | Complexity |
|----------------------------------|-------------|------------|
| `UdfpsControllerOverlay.kt`      | **Major**   | High       |
| `UdfpsController.java`           | **Medium**  | Medium     |
| Dagger module (new qualifier)    | **Minor**   | Low        |
| `UdfpsOverlayInteractor.kt`      | **None/Minor** | Low     |
| `UdfpsTouchOverlayBinder.kt`     | **Minor**   | Low        |
| `UdfpsControllerOverlayTest.kt`  | **Medium**  | Medium     |
| `UdfpsControllerTest.java`       | **Medium**  | Medium     |
| New: `UdfpsThreadModule.kt`      | **New**     | Low        |
| `UdfpsTouchOverlayBinder.kt`     | **Medium**  | Medium     |

**Total files changed: ~8**
**Estimated complexity: Medium-High**

### Files NOT Changed (important for scope control)

- `UdfpsOverlayInteractor.kt` — no window ops, stays as-is
- `UdfpsAnimationViewController.kt` — deprecated animation path
- `UdfpsDisplayModeProvider` — HBM toggle stays on main thread
- `FingerprintManager` interactions — all stay on main thread
- `KeyguardTransitionInteractor` — unaffected

---

## Feature Flag Strategy

This change should be gated behind an aconfig flag:

```
flag {
    name: "udfps_dedicated_window_thread"
    namespace: "systemui"
    description: "Move UDFPS window add/remove operations to a dedicated thread"
    bug: "505275270"
}
```

When the flag is **off**, the current behavior is preserved (all ops on main
thread). When **on**, window ops are dispatched to the UDFPS thread.

---

## Testing Plan

### Unit Tests
- `UdfpsControllerTest`: Verify show/hide still function correctly with async
  window operations.
- `UdfpsControllerOverlayTest`: Verify `addView`/`removeView` are called on the
  UDFPS thread; touch events are forwarded to main.
- Thread-safety tests: Verify concurrent show/hide doesn't crash.

### Integration / Manual Testing
1. **AOD → Lockscreen transition**: Verify no jank, UDFPS icon appears correctly.
2. **Lock screen fingerprint unlock**: Touch + authenticate flows work.
3. **BiometricPrompt UDFPS**: Enrollment and auth via BP still work.
4. **Accessibility**: TalkBack touch exploration on UDFPS sensor.
5. **Screen rotation with UDFPS**: Overlay repositions correctly.
6. **AOD finger-down**: Wake + authenticate flow.

### Performance Validation
- Compare `KEYGUARD_TRANSITION_AOD_TO_LOCKSCREEN` CUJ metrics before/after:
  - `missed_app_frames` should decrease significantly
  - `missed_sf_frames` should decrease
- Verify the `UdfpsAddView` trace slice timing is no longer on the main thread
  critical path.

---

## Alternatives Considered

### 1. Pre-create the UDFPS window and keep it persistent

**Pros:** No `addView`/`removeView` jank at all.
**Cons:** Persistent window consumes resources even when not needed. Security
concern — the touch-sensitive overlay is always present. Changes the
`IUdfpsOverlayController` contract with FingerprintService.

### 2. Make `addView` asynchronous via `WindowManager` API changes

**Pros:** Cleanest solution, benefits all system UI windows.
**Cons:** Requires framework changes (not just SystemUI). Long timeline.

### 3. Defer UDFPS window addition until after the transition completes

**Pros:** Simple, no threading changes.
**Cons:** UDFPS sensor would not be functional during the transition window
(user could miss a fingerprint attempt). Breaks the AOD → unlock use case.

---

## Design Decisions (Resolved)

1. **Dedicated thread, not reusing existing.** We will create a new
   `HandlerThread("udfps.uithread")` rather than reusing `@BiometricsBackground`.
   View hierarchy operations require a `Looper`, and a dedicated thread avoids
   contention with other biometric background work.

2. **Inflate on `udfps.uithread`.** View inflation moves to the UDFPS UI thread
   alongside `addView`. This saves ~5ms on main and ensures the view is created
   on the same thread that owns its `ViewRootImpl`. Theme/resource resolution
   is safe using the injected `@Main Context`.

3. **Thread assertions everywhere.** All methods in `UdfpsControllerOverlay`
   that touch the view or call `WindowManager` will include
   `assertIsUdfpsUiThread()` checks. This mirrors the existing
   `mExecution.assertIsMainThread()` pattern and catches violations immediately
   in debug builds.

4. **`UdfpsTouchOverlayBinder` runs on `udfps.uithread`.** Provide a
   `CoroutineScope` backed by the UDFPS UI thread's Looper so that flow
   collection and view binding happen on the correct thread.

5. **`UDFPS_UI_OVERLAY_SHOWN` waits for attach.** The `onUdfpsUiEvent` call
   to FingerprintService is dispatched only after `onViewAttachedToWindow`
   fires on `udfps.uithread` (then posted to main). This guarantees the view
   is actually attached before notifying the HAL.

---

## Implementation Plan (CL Split)

To minimize risk and allow for easier review, this change is split into a chain of 3 smaller CLs:

1. **CL 1 (Infrastructure)**: Adds the `udfps_dedicated_window_thread` flag and the `@UdfpsUiThread` Dagger qualifier with a `HandlerThread("udfps.uithread")` provider. Zero behavioral change.
2. **CL 2 (Wiring)**: Injects the handler into `UdfpsController` and passes it to `UdfpsControllerOverlay`. Adds utility fields but keeps behavior unchanged (flag defaults to off).
3. **CL 3 (Behavioral Change)**: Implements the actual threading split, moving view inflation and WindowManager operations to `udfps.uithread`, and adding touch forwarding to the main thread.
