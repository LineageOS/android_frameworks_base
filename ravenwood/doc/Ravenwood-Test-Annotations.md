# Ravenwood Test Annotations

This document describes annotations used to control test execution on Ravenwood.

## `@DisabledOnRavenwood`

Disables a test class or method when running on Ravenwood. It has no effect on device-side runs.

When a test is disabled, it throws `org.junit.AssumptionViolatedException`, which is treated as "ignored" by test runners.

### Crucial Requirement for Bivalent Tests

For bivalent tests (tests that run on both device and Ravenwood), you must add `ravenwood-junit` to the `static_libs` of the **device-side** test target in `Android.bp` to make the annotation available during device-side compilation.

Example `Android.bp`:
```bp
android_test {
    name: "MyDeviceTest",
    static_libs: [
        "ravenwood-junit",
        // ...
    ],
    // ...
}
```

### Parameters

*   **`blockedBy`** (`Class<?>[]`, default: `{}`):
    List of classes not yet supported by Ravenwood that this test depends on.
    Example: `@DisabledOnRavenwood(blockedBy = {UnsupportedClass.class})`
*   **`reason`** (`String`, default: `""`):
    Free-form text explaining why the test is disabled.
    Example: `@DisabledOnRavenwood(reason = "Requires unsupported feature X")`
*   **`bug`** (`long`, default: `0`):
    Tracking bug ID.
    Example: `@DisabledOnRavenwood(bug = 123456789)`

Combined Example:
```java
@DisabledOnRavenwood(
    blockedBy = {SomeFrameworkClass.class},
    reason = "SomeFrameworkClass is not yet supported",
    bug = 123456789
)
@Test
public void testFeature() {
    // ...
}
```

## `@EnabledOnRavenwood`

Enables a test class or method on Ravenwood.

### Precedence Rules

*   Method-level annotations take precedence over class-level annotations.
*   `@EnabledOnRavenwood` takes precedence over `@DisabledOnRavenwood`.

Example: If a class is marked `@DisabledOnRavenwood`, but a specific method in it is marked `@EnabledOnRavenwood`, that method *will* run on Ravenwood.

## Overriding Annotations in Subclasses

### Class-level Overriding

Because both `@DisabledOnRavenwood` and `@EnabledOnRavenwood` are `@Inherited`, they apply to subclasses by default.

*   **Enabling a subclass of a disabled base class:**
    If a base class is annotated with `@DisabledOnRavenwood`, you can enable a subclass by annotating it with `@EnabledOnRavenwood`.
    ```java
    @DisabledOnRavenwood(reason = "Base not supported yet")
    public class BaseTest { ... }

    @EnabledOnRavenwood
    public class SubTest extends BaseTest { ... } // This will run on Ravenwood
    ```
*   **Disabling a subclass of an enabled base class:**
    If a base class is enabled (default, with no annotations), you can disable a subclass by annotating it with `@DisabledOnRavenwood`.
    *(Note: If the base class is explicitly annotated with `@EnabledOnRavenwood`, annotating the subclass with `@DisabledOnRavenwood` will **not** work to disable it due to precedence rules).*

