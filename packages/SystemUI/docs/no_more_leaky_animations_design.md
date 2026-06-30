# Design Doc: No More Leaky Animations (Rev 14)

![Summary Infographic](imgs/design_summary_infographic.png)

## 1. Problem
Long-running or leaking animations in SystemUI are a major source of standby power drain and CPU jank. For example, in [**b/520507665**](https://b.corp.google.com/issues/520507665) (where the root cause is unconfirmed) and [**b/431188311**](https://b.corp.google.com/issues/431188311) (a previous SideFPS fingerprint icon leak), looping lockscreen fingerprint animators ran continuously at 120 FPS when the screen was off, causing a 25% (8mW) power regression on Pixel devices.

Currently, triaging these from field (AOT) traces is difficult:
- `ValueAnimator` is trace-labeled simply as `"animator"`.
- `ObjectAnimator` only appends the property (e.g., `"animator:alpha"`), lacking target View context.
- `LottieValueAnimator` defaults to `"animator"` with no asset file name.
- Trace slices contain no information about *what* the animator is targeting or *who* started it. The only way to identify them today is by correlating slice timing with other visible events in the trace, which is unreliable and error-prone.
- **Ring buffer eviction**: for long-running leaks, the animation may have been running for hours before a trace is collected. The startup event gets evicted from the Perfetto ring buffer, so even if we add callstack attribution at startup, it won't be present in the trace. We need identity context baked into every per-frame slice.

![Trace before vs after enrichment](imgs/perfetto_trace_leak_mockup.png)

### Existing Mitigations and Why They Are Insufficient

**No leak detection in `ValueAnimator`**: There is currently **no built-in mechanism** in `ValueAnimator` or `AnimationHandler` to detect long-running or leaking animations. An animation with `INFINITE` repeat count will run indefinitely without any warning, log, or trace marker. This design adds one (see Section 4, Tier 1E).

**Lottie internal tracing**: Lottie has a tracing toggle (`L.setTraceEnabled`) but enabling it is too heavy — it traces every layer draw, trim path, and saveLayer, causing massive trace buffer bloat (previously attempted in [ag/35824902](https://googleplex-android-review.git.corp.google.com/c/platform/frameworks/base/+/35824902)). It also lacks composition/asset identifiers, so multiple running Lotties look identical.

---

## 2. Background: How Android Animations are Dispatched

![Animation Frame Dispatch Architecture](imgs/animation_scheduling_square.png)

### `AnimationHandler`
[`AnimationHandler`](file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/core/java/android/animation/AnimationHandler.java) is the central hub that drives all standard `ValueAnimator` and `ObjectAnimator` instances. It is a per-thread singleton that:
1. Receives animator registrations via `addAnimationFrameCallback(callback)`.
2. Registers itself as a `Choreographer.FrameCallback`.
3. On each `Choreographer` vsync frame, calls `doAnimationFrame()` on all registered animators.

All standard framework animators (`ValueAnimator`, `ObjectAnimator`, `AnimatorSet` children) go through `AnimationHandler`. This makes it the natural instrumentation point for framework animators.

### Lottie's Direct Choreographer Usage
`LottieValueAnimator` extends `ValueAnimator` but **does not** use `AnimationHandler`. Instead, it implements `Choreographer.FrameCallback` directly and calls `Choreographer.getInstance().postFrameCallback(this)`. Because of this:
- `AnimationHandler` instrumentation does not catch Lottie.
- Lottie's `doFrame` does not call `ValueAnimator.doAnimationFrame()`, so any future leak detection added to the framework path will not cover Lottie either.

### Compose (out of scope)
Compose animations use a separate mechanism (`MonotonicFrameClock` → `AndroidUiFrameClock` → `Choreographer`). They do not use `ValueAnimator` or `AnimationHandler`. Compose animation leaks have not been a significant issue in practice, so **Compose is explicitly out of scope for this design**.

### Ring Buffer Eviction Problem

Perfetto uses a **ring buffer** for trace data in AOT mode. When the buffer fills up, the oldest events are overwritten. For a leaking animation that has been running for hours (or days) before a trace is collected, this has a critical consequence: **the animation's start event is gone**. Only the most recent N seconds of per-frame slices remain in the buffer.

This means any tracing strategy that relies solely on a one-time startup event (e.g., logging a callstack when the animator is first registered) will fail for the exact class of bugs we care about most — long-running leaks.

**How this design addresses it:**

1. **Self-describing per-frame slices (Tier 1, AOT-safe)**: The enriched trace names are emitted on **every frame**, not just at animation start/end. `AnimationHandler.doAnimationFrame()` calls `getNameForTrace()` each frame to label the trace slice, and Lottie's `doFrame()` does the same via `getTraceName()`. Because these names are cached strings, they carry full identity context (target class, view ID, asset name) with zero allocation cost per frame. Even if the animation has been leaking for hours and the start event is long gone, the most recent frame slices in the buffer still tell you exactly what's running. For example, `animator:StatusBarView(id/status_bar):alpha` or `LottieValueAnimator#doFrame[udfps_aod_fp]`.

2. **Identity hash for grouping (Tier 1, AOT-safe)**: The `AnimationFrameCallback` wrapper slice includes an identity hash code (e.g., `AnimationFrameCallback:ValueAnimator@12345678`). Since the hash is stable for the lifetime of an animator object and is present on every per-frame slice, it lets you:
   - **Count distinct animators**: if 3 different `ValueAnimator` instances are running, you see 3 distinct hashes.
   - **Track lifecycle**: by scanning the trace for when a hash first appears and last appears, you can estimate how long the animator has been active within the trace window.
   - **Correlate with other events**: if you see the same hash in both `AnimationFrameCallback:ValueAnimator@12345678` and `animator:StatusBarView(id/status_bar):alpha`, you know they refer to the same instance.

3. **Startup callstack (Tier 2, local debugging only)**: The `debug.animation_leaks` Perfetto category is **never enabled in AOT**. It is only for short, targeted local profiling sessions where the start event will still be in the buffer. In AOT, points 1 and 2 above are the primary identification mechanism.

---

## 3. Goals
- **[AOT]** Identify running animators in Perfetto by class, target, and property — on every per-frame slice, so they remain identifiable even when startup events are ring-buffer-evicted.
- **[AOT]** Make Lottie animations identifiable by asset/resource name in AOT traces.
- **[Local debugging]** Capture the startup callstack of an animation for targeted profiling sessions.
- Zero performance impact when tracing is off.

---

## 4. Proposed Changes

Changes are organized into two tiers based on whether they are safe for Always-On Tracing (AOT) in production.

### Tier 1: AOT-Safe (enriched per-frame slice names)

These changes only add cached string context to existing trace slices. They are guarded by `Trace.isEnabled()` (a ~10ns JNI check) and involve no allocations after the first frame.

#### A. `ObjectAnimator.getNameForTrace()` — Enrich with Target + View ID

Override `getNameForTrace()` to include the target class, View ID, and property. The result is cached and invalidated on `setTarget()` or `setPropertyName()`:

```java
private String mCachedTraceName;

@Override
String getNameForTrace() {
    if (mCachedTraceName != null) return mCachedTraceName;

    Object target = getTarget();
    if (target == null) return "animator:" + getPropertyName();

    String targetName = target.getClass().getSimpleName();
    if (target instanceof View) {
        View view = (View) target;
        int id = view.getId();
        if (id != View.NO_ID) {
            try {
                targetName += "(id/" + view.getResources().getResourceEntryName(id) + ")";
            } catch (Resources.NotFoundException e) { /* ignore */ }
        }
    }
    mCachedTraceName = "animator:" + targetName + ":" + getPropertyName();
    return mCachedTraceName;
}
```

**Example trace output** (before → after):
```
Before: animator:alpha
After:  animator:StatusBarView(id/status_bar):alpha
```

#### B. `ValueAnimator.setTraceName()` — Manual Labeling API

Add a new `@hide` API on `ValueAnimator` to let framework developers assign a meaningful name:
```java
// ValueAnimator.java
private String mTraceName;

/** @hide */
public void setTraceName(String name) {
    mTraceName = name;
}

@Override
String getNameForTrace() {
    if (mTraceName != null) return mTraceName;
    return super.getNameForTrace();
}
```

**Example usage**:
```java
ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
animator.setTraceName("CollapsePanelAnimation");
animator.start();
```

**Example trace output**:
```
Before: animator
After:  CollapsePanelAnimation
```

#### C. Lottie: Dynamic Trace Names in `doFrame` and `playAnimation`

To keep changes upstreamable to the Airbnb Lottie project, we only use standard public `android.os.Trace` APIs.

**C1. Thread the resource/asset name into `LottieComposition`**:
```java
// LottieComposition.java
private String sourceName; // e.g. "udfps_aod_fp" or "charging_animation.json"
public void setSourceName(String name) { this.sourceName = name; }
public String getSourceName() { return sourceName; }
```
Set from `LottieCompositionFactory` using `context.getResources().getResourceEntryName(rawRes)` or the asset filename.

**C2. Cache and use dynamic trace names in `doFrame`**:
```java
// LottieValueAnimator.java
private String cachedTraceName;

private String getTraceName() {
    if (cachedTraceName != null) return cachedTraceName;
    if (composition != null && composition.getSourceName() != null) {
        cachedTraceName = "LottieValueAnimator#doFrame[" + composition.getSourceName() + "]";
    }
    return cachedTraceName != null ? cachedTraceName : "LottieValueAnimator#doFrame";
}

@Override public void doFrame(long frameTimeNanos) {
    postFrameCallback();
    if (composition == null || !isRunning()) return;

    boolean isTracing = Trace.isEnabled();
    if (isTracing) Trace.beginSection(getTraceName());

    // ... existing frame logic ...

    if (isTracing) Trace.endSection();
}
```
Cache is cleared in `setComposition()` and `clearComposition()`.

**C3. Wrap `playAnimation` body in a trace section**:
```java
@MainThread
public void playAnimation() {
    boolean isTracing = Trace.isEnabled();
    if (isTracing) {
        String src = (composition != null && composition.getSourceName() != null)
                ? composition.getSourceName() : "unknown";
        Trace.beginSection("LottiePlayAnimation[" + src + "]");
    }

    running = true;
    notifyStart(isReversed());
    setFrame((int) (isReversed() ? getMaxFrame() : getMinFrame()));
    lastFrameTimeNs = 0;
    repeatCount = 0;
    postFrameCallback();

    if (isTracing) Trace.endSection();
}
```

**Example trace output** (before → after):
```
Before: LottieValueAnimator#doFrame
After:  LottieValueAnimator#doFrame[udfps_aod_fp]
```

#### D. AnimatorSet
`AnimatorSet` delegates to its child animators, each going through `AnimationHandler`. The per-child instrumentation above is sufficient. The startup callstack (Tier 2) naturally shows `AnimatorSet.start()`, grouping the children.

#### E. Long-Running Animation Detection (`[LEAK?]` marker)

Add a per-animator frame counter to detect animations that have been running for an unusually long time. This is AOT-safe because it's just an integer increment per frame.

**For framework animators** — in `AnimationHandler.doAnimationFrame()`, maintain a per-callback frame counter. When the count crosses a threshold (e.g., 1000 frames ≈ 17s at 60fps), emit a Perfetto instant event with a `[LEAK?]` tag:

```java
// AnimationHandler.java — inside the frame dispatch loop
callback.mFrameCount++;
if (callback.mFrameCount == LEAK_THRESHOLD && Trace.isEnabled()) {
    Trace.instant(Trace.TRACE_TAG_VIEW,
            "[LEAK?] " + callback.getNameForTrace()
            + " running for " + callback.mFrameCount + " frames");
}
```

The threshold is a constant (e.g., `LEAK_THRESHOLD = 1000`). The instant event fires **once** when the threshold is crossed, not on every subsequent frame. The counter resets when the animation ends or is cancelled.

**For Lottie** — add the same counter in `LottieValueAnimator.doFrame()`:

```java
// LottieValueAnimator.java — in doFrame()
mFrameCount++;
if (mFrameCount == LEAK_THRESHOLD && Trace.isEnabled()) {
    Trace.instant(Trace.TRACE_TAG_VIEW,
            "[LEAK?] " + getTraceName() + " running for " + mFrameCount + " frames");
}
```

The `[LEAK?]` instant event is easy to find in traces: search for `LEAK?` in the Perfetto UI. Combined with the enriched per-frame slice names, it immediately tells you which animation is leaking and what it targets.

---

### Tier 2: Local Debugging Only (structured callstack capture)

These changes capture Java stacktraces at animation startup and emit them to the Perfetto buffer. **They are too expensive for AOT** (~100-500μs per call due to `Thread.currentThread().getStackTrace()`). They are guarded by a dedicated Perfetto category that is disabled by default and only enabled during targeted local profiling.

#### E. Perfetto Category
Define a new category in [`PerfettoCategories.java`](file:///usr/local/google/home/nicomazz/Android/main/frameworks/base/core/java/android/os/PerfettoCategories.java):
```java
public static final PerfettoTrace.Category ANIMATION_LEAKS =
        new PerfettoTrace.Category("debug.animation_leaks");
```

This category is **never enabled in AOT configs**. It is only turned on manually for local debugging via the Perfetto trace config.

However, since some tooling and profiling setups enable all Perfetto categories blindly, the category check alone is not sufficient to protect production. We add a second guard via a system property:
```
persist.debug.animation_leaks.callstacks=1
```
Both the category **and** the sysprop must be enabled for callstack collection to fire. This ensures that even if someone enables all categories, the expensive stack walking does not activate unless explicitly opted in.

#### F. Callstack Emission at Animation Start (`AnimationHandler.java`)
When an animator registers via `addAnimationFrameCallback`, emit the caller callstack:
```java
if (android.os.Flags.perfettoSdkTracingV3()
        && PerfettoCategories.ANIMATION_LEAKS.isEnabled()
        && SystemProperties.getBoolean(
                "persist.debug.animation_leaks.callstacks", false)) {
    String eventName = "AnimatorStart:" + callback.getClass().getSimpleName()
            + "@" + System.identityHashCode(callback);
    PerfettoTrace.expensiveDebugCallStack(
            PerfettoCategories.ANIMATION_LEAKS, eventName,
            Thread.currentThread().getStackTrace()
    ).emit();
}
```

This is only in framework code (`AnimationHandler`), not in Lottie changes, so it doesn't affect upstreamability.

**Example structured callstack in Perfetto UI**:
```
[Instant: AnimatorStart:ValueAnimator@12345678]
  └─ Callstack:
       android.animation.AnimationHandler.addAnimationFrameCallback
       android.animation.ValueAnimator.start
       com.android.systemui.shade.NotificationPanelViewController.startCollapseAnimation:412
```

---

## 5. Performance Summary

| Change | Tier | Guard | Per-frame cost | AOT-safe? |
| :--- | :--- | :--- | :--- | :--- |
| `ObjectAnimator.getNameForTrace()` | 1 | `Trace.isEnabled()` | ~10ns (cached string return) | ✅ Yes |
| `ValueAnimator.setTraceName()` | 1 | `Trace.isEnabled()` | ~10ns (cached string return) | ✅ Yes |
| Lottie `doFrame` trace name | 1 | `Trace.isEnabled()` | ~10ns (cached string return) | ✅ Yes |
| Lottie `playAnimation` trace | 1 | `Trace.isEnabled()` | One-time per play | ✅ Yes |
| `[LEAK?]` detection (frame counter) | 1 | `Trace.isEnabled()` (at threshold only) | ~1ns (int increment) | ✅ Yes |
| Callstack at `addAnimationFrameCallback` | 2 | `ANIMATION_LEAKS.isEnabled()` + sysprop | 100-500μs (stack walk) | ❌ No |

---

## 6. Upstreaming Lottie Changes

Because Lottie is an external third-party library managed by Airbnb, any modifications to `external/lottie` in AOSP should be structured to facilitate clean upstreaming. This minimizes AOSP maintenance overhead and avoids code divergence.

### Upstream Design Constraints
To ensure the PR is accepted by the upstream maintainers:
1. **No Platform-Internal APIs**: The changes must not reference hidden Android APIs, custom Perfetto categories (`PerfettoTrace`), or internal build flags (`android.os.Flags`). Only public `android.os.Trace` methods (`isEnabled`, `beginSection`, `endSection`, `instant`) are used, which compile cleanly in any 3P environment.
2. **Zero Allocation Overhead**: When system tracing is disabled, the code must have zero runtime overhead. Trace names are built and cached once (invalidated only on composition changes) to prevent per-frame string allocations.
3. **No Behavioral side-effects**: Threading the `sourceName` from `LottieCompositionFactory` to `LottieComposition` is a purely additive metadata change with no impact on layout, rendering, or animation progression.

### Upstreaming Strategy

```mermaid
graph TD
    A[Implement changes in AOSP fork external/lottie] --> B[Unblock local SystemUI profiling & validation]
    B --> C[Create PR in upstream airbnb/lottie-android GitHub]
    C --> D[Address upstream review feedback & get PR merged]
    D --> E[Sync AOSP external/lottie with next upstream release]
    E --> F[AOSP local patch delta goes to zero]
```

1. **Step 1 (Local patch)**: Apply the dynamic naming and frame-counter leak detection patches directly in AOSP's `external/lottie` first. This immediately unblocks our internal leak investigation and testing in SystemUI.
2. **Step 2 (GitHub PR)**: Submit a PR to `airbnb/lottie-android` containing the exact same changes (dynamic trace name caching and `[LEAK?]` frame counting).
3. **Step 3 (Re-sync)**: Once the PR is merged and a new version of Lottie is released, update `external/lottie` to the new upstream tag, eliminating the local fork delta.
