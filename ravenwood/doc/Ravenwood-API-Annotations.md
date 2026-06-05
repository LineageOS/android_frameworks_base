# Ravenwood API Annotations

By default, the Ravenwood runtime provides "stub" versions of Android framework classes. This means all classes, fields, and methods are visible to tests (allowing them to compile and be mocked), but calling any framework method will throw an exception.

The annotations listed below are used to preserve the original Java implementation, or to define alternative behaviors (like redirection or replacement) for specific classes and methods on Ravenwood.

All the annotations are in the package `android.ravenwood.annotation`.

## Ravenwood Annotation Allowlist

To ensure Ravenwood annotations are not mistakenly added to the wrong classes, the Ravenwood team maintains an allowlist of classes that are permitted to use them.

*   **Allowlist File:** `frameworks/base/ravenwood/texts/ravenwood-annotation-allowed-classes.txt`
*   **Format:**
    *   Package-wide: `android.package.name.*`
    *   Per-class: `android.package.name.ClassName`
*   **Sorting:** The file must be kept alphabetically sorted. Use `frameworks/base/ravenwood/scripts/sort-annotation-allowlist.py` to sort it.
*   **Notes:**
    *   Only top-level classes need to be included in the allowlist.

## Ravenwood API Annotations

### `@RavenwoodKeepWholeClass`

Marks that the entire class can be used on Ravenwood as-is. For example, exception classes and POJO classes are typically safe to keep wholly. However, an explicit opt-in is still required (for now) to ensure there are no future compatibility issues.

You can add other annotations, such as `@RavenwoodReplace`, `@RavenwoodRedirect`, `@RavenwoodIgnore`, and `@RavenwoodThrow`, on individual methods to override this behavior.

This annotation propagates to nested classes.


### `@RavenwoodKeepPartialClass`

Marks a class when only some of its methods can be used as-is.

Add `@RavenwoodKeep` on individual methods to enable specific APIs. Other methods will still throw.

Note: The class initializer (static initializer block, i.e., `static {}`) *will be deleted*. This means static member variables will not be initialized automatically. For example, if the class has `static final MyClass sInstance = new MyClass()`, then **`sInstance` will be null on Ravenwood** because the instantiation is executed within the implicit static initializer. Add `@RavenwoodKeepStaticInitializer` to the class to keep the static initializer (including the implicit one).

Only the outermost class needs this annotation, even when adding annotations to nested class members.


### `@RavenwoodKeep`

Add this to individual methods to enable them as-is. Use this inside `@RavenwoodKeepPartialClass`.

### `@RavenwoodKeepStaticInitializer`

Keeps the static initializer block (`static {}`), including the implicit one. This is necessary because Java does not allow annotations directly on static initializer blocks.


If you want to keep the static initializer running but need to skip or change how a specific static field is initialized, use `@RavenwoodKeepStaticInitializer` and delegate the initialization to a helper method annotated with `@RavenwoodReplace`.

Example (similar to `Choreographer`):
```java
@RavenwoodKeepPartialClass
@RavenwoodKeepStaticInitializer
public class MyClass {
    // This static field needs initialization, but the default logic might fail on Ravenwood.
    private static final long DEFAULT_DELAY = getDefaultDelay();

    // Replaced method to return a safe value on Ravenwood
    @RavenwoodReplace
    private static long getDefaultDelay() {
        return SystemProperties.getLong("some.device.prop", 10); // Might fail on Ravenwood
    }

    private static long getDefaultDelay$ravenwood() {
        return 1; // Safe default for Ravenwood
    }
}
```

### `@RavenwoodIgnore`

Add this to a method to safely no-op it. The method body will be completely removed, and if it has a return type, the default value (e.g., `0`, `false`, `null`) will be returned.

### `@RavenwoodThrow`

Add this to individual methods inside `@RavenwoodKeepWholeClass` to make them throw exceptions. Use it when most methods in the class work as-is, but some are not supported on Ravenwood.

### `@RavenwoodReplace`

Provides an alternative implementation. Use it when the original method does not work on Ravenwood but cannot simply be ignored.

```java
    @RavenwoodReplace
    public void myFunction() {
        // This does something that does not work on Ravenwood.
    }

    private void myFunction$ravenwood() {
        // Provide alternative implementation.
    }
```

> [!IMPORTANT]
> The replacement method (e.g., `myFunction$ravenwood`) is compiled into the device-side binary, and there's no automatic stripping yet. To avoid binary bloat, `@RavenwoodReplace` should only be used with small replacement functions. For larger implementations, use `@RavenwoodRedirect`.


### `@RavenwoodRedirect` / `@RavenwoodRedirectionClass`

Similar to `@RavenwoodReplace`, but this allows putting the alternative method in a separate redirection class.

Example:
In `Handler.java`:
```java
@RavenwoodKeepWholeClass
@RavenwoodRedirectionClass("Handler_ravenwood")
public class Handler {
    @RavenwoodRedirect
    public void dispatchMessage(@NonNull Message msg) {
        dispatchMessageImpl(msg);
    }
}
```

In `Handler_ravenwood.java` (typically in the same directory, but excluded from device builds):
```java
public class Handler_ravenwood {
    public static void dispatchMessage(Handler handler, @NonNull Message msg) {
        // Alternative implementation for Ravenwood
    }
}
```

*   **Benefits:**
    *   Avoids bloating the device-side binary because the `_ravenwood` class is excluded from the device build.
    *   The `_ravenwood` class can access Ravenwood-specific runtime classes.
*   **Limitations:**
    *   The redirection class cannot access private members of the original class directly.


### `@RavenwoodSupported`

Use this annotation on superclass or interface methods when the actual implementation is supported by a specific subclass on Ravenwood. This is primarily for documentation and dashboard tracking.

Example:
In `Context.java` (superclass):
```java
public abstract class Context {
    @RavenwoodSupported(type = SupportType.SUBCLASS, subclass = "ContextImpl")
    public abstract ClassLoader getClassLoader();
}
```

In `ContextImpl.java` (subclass):
```java
@RavenwoodKeepPartialClass
@RavenwoodProvidingImplementation(target = Context.class)
public class ContextImpl extends Context {
    @Override
    @RavenwoodKeep
    public ClassLoader getClassLoader() {
        return mPackageInfo.getClassLoader();
    }
}
```

### Other Annotations

The other `@Ravenwood*` are normally only used by the Ravenwood core team members. Typical users do not need to ues them.
