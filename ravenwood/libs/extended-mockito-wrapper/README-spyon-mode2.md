# Supporting `ExtendedMockito.spyOn()` via Companion Mock Delegation (Mode 2 - THIS APPROACH DOES NOT WORK)

## Executive Summary
We have explored a second, theoretically safer possibility for supporting `ExtendedMockito.spyOn()` (in-place spying) on Ravenwood without using Mockito internals or unsafe reflection. We designed a **Companion Mock Delegation** pattern combined with **runtime ByteBuddy retransformation**.

However, during actual implementation and verification, we discovered a **fatal architectural limitation** related to **Bytecode Erasure** that makes this approach **completely unusable** at runtime. It is documented here for future reference so that we won't attempt this approach again.

---

## Why This Approach Doesn't Work: Bytecode Erasure

When `spyOnWithByteBuddy()` (mode 2) is called on an instance of `TestClass`, it dynamically redefines `TestClass` at runtime using ByteBuddy:
```java
new net.bytebuddy.ByteBuddy().redefine(clazz)...make().load(...)
```
Because we are redefining the class at runtime outside of Mockito's agent, ByteBuddy locates the class bytes from the classpath resource (on disk), which are the **original, un-instrumented bytes**. 

Redefining the class this way **completely erases all previous runtime bytecode instrumentations** applied to `TestClass` by Mockito's agent. Specifically:

1. **Mockito's Instance Mocking is erased**: The companion `mockDelegate` loses its Mockito advice and stops intercepting calls. It fails to consume the `verificationMode` set during `verify(val)`, leaving it permanently pending. When the next normal call `ref.instanceMethod("bar")` is executed, Mockito's handler sees the leftover `verificationMode`, treats the call as a verification (which returns `null`), and fails the assertion.
2. **Mockito's Static Mocking is erased**: Any subsequent static mocking tests (like `testMixedMocking`, `testClearInvocations`, and `testStaticMockWithMatchers`) that try to mock `TestClass.class` fail with `MissingMethodInvocationException` because `TestClass` has lost its static mocking instrumentation.

### Conclusion
Chaining runtime bytecode retransformations independently of Mockito's agent causes them to interfere with and erase each other. Without deeply integrating into Mockito's internal `ClassFileTransformer` (which is private), we **cannot safely redefine the class at runtime without breaking Mockito**.

Therefore, **Mode 1 (using Mockito internals via reflection to register the spy in Mockito's existing maps) is the only practically viable approach at runtime**, as it cleanly leverages Mockito's already working instrumentation without trying to redefine the class again.

---

## Architectural Overview: Companion Mock Delegation (Theoretical Design)

For reference, this was the theoretical design of the companion mock delegation:

Instead of forcing Mockito to think the existing instance `toSpy` is a mock, we create a companion Mockito mock `mockDelegate` of the same class. 

- `toSpy` remains the object used by the test and system-under-test.
- `mockDelegate` acts as the "brains" for stubbing and verification.
- `ExtendedMockito` wrapper and a runtime ByteBuddy interceptor bridge the two.

```
[Test] -> interacts with -> [toSpy] (Existing Instance)
                              |
                      (ByteBuddy Advice)
                              |
                              v
[ExtendedMockito] -> delegates stub/verify -> [mockDelegate] (Companion Mock)
```

### 1. Initialization & Runtime Instrumentation (`spyOnSafe`)
When `ExtendedMockito.spyOn(toSpy)` is called:
1. We create a standard Mockito mock of the same class:
   `Object mockDelegate = Mockito.mock(toSpy.getClass());`
2. We register the mapping `toSpy -> mockDelegate` in `CustomSpyManager`.
3. **Runtime ByteBuddy Retransformation**: We dynamically instrument the class of `toSpy` at runtime. Using the JVM's `Instrumentation` API via ByteBuddy, we redefine the class and inject `MyCustomSpyAdvice` into all virtual methods.

#### Bypassing Compile-time `core_current` Restrictions
The `extended-mockito-wrapper` library is compiled against the restricted `core_current` Android API surface, which **excludes** the Java Instrumentation API (`java.lang.instrument.*`). 
To bypass this compile-time block, `CustomSpyManager` loads `ByteBuddyAgent`, `Instrumentation`, and `ClassReloadingStrategy` **dynamically at runtime using reflection**. Since Ravenwood tests run on a standard host JDK, these classes are fully present at runtime.

### 2. Stubbing (`doReturn().when(toSpy)`)
Mockito's `Stubber.when(mock)` fails if `mock` is not recognized as a Mockito mock. We solve this by updating `StaticCapableStubber.when(T mock)` to check if it is a custom spy and automatically unwrap it:
```java
    @Override
    public <T> T when(T mock) {
        if (ExtendedMockito.CustomSpyManager.isSpy(mock)) {
            mock = (T) ExtendedMockito.CustomSpyManager.getMockDelegate(mock);
        }
        return stubber.when(mock);
    }
```
The test then calls `mockDelegate.method()` (returned by `when`), and Mockito successfully registers the stub on `mockDelegate`.

### 3. Interception & Delegation
When a virtual method `toSpy.method(args)` is called during the test, our injected `MyCustomSpyAdvice` intercepts it:
1. **Recursion Prevention**: It checks a `ThreadLocal<Boolean> sInRealMethod` flag. If `true`, it bypasses interception and calls the real method body (preventing infinite recursion).
2. It constructs a simulated `Invocation` on `mockDelegate` using Mockito's public `InvocationFactory`.
3. It inspects the stubbings of `mockDelegate` using public APIs:
   ```java
   for (Stubbing stubbing : Mockito.mockingDetails(mockDelegate).getStubbings()) {
       if (stubbing instanceof MatchableInvocation matchable) {
           if (matchable.matches(invocation)) {
               // Match found! Return the stubbed value.
               return stubbing.answer(invocation);
           }
       }
   }
   ```
4. **If Stubbed**: We return the stubbed value returned by `stubbing.answer()`.
5. **If NOT Stubbed**:
   - We delegate to Mockito's handler: `Mockito.mockingDetails(mockDelegate).getMockHandler().handle(invocation)`.
   - Since it's not stubbed, Mockito calls the `RealMethodBehavior` we defined.
   - Our `RealMethodBehavior` sets `sInRealMethod` to `true`, calls `method.invoke(toSpy, args)` via reflection, and resets the flag in a `finally` block.
   - **Exception Unwrapping**: Any exception thrown by `method.invoke` is caught as `InvocationTargetException`. We unwrap it and use a `sneakyThrow` helper to propagate the original cause (checked or unchecked) back to the caller.

### 4. Verification & State Management
We overrote the following public methods in `ExtendedMockito.java` to automatically resolve the custom spy to its companion mock:
- **`verify(mock)` / `verify(mock, mode)`**: Forwards the verification to `mockDelegate`. Since we forwarded and recorded all execution invocations on `mockDelegate`, Mockito's standard verification passes or fails correctly.
- **`reset(mocks)`**: Resets the companion `mockDelegate` state.
- **`clearInvocations(mocks)`**: Clears recorded invocations on `mockDelegate`.
- **`verifyNoMoreInteractions(mocks)`** / **`verifyNoInteractions(mocks)`**: Forwards checks to `mockDelegate`.

---

## Detailed Public API Usage

This design is made possible by several powerful, public Mockito and ByteBuddy APIs designed for framework integration:

1. **`Mockito.framework().getInvocationFactory()`**: Allows programmatically creating `Invocation` objects to simulate calls.
2. **`Mockito.mockingDetails(mock)`**: Gives access to `getStubbings()` and `getMockHandler()` programmatically.
3. **`org.mockito.invocation.MatchableInvocation`**: A public interface that can match an `Invocation` against stubbing criteria (including complex argument matchers like `anyString()`, `eq()`, etc.).
4. **`net.bytebuddy.asm.Advice`**: Allows clean method entry/exit interception with support for skipping the original method body and dynamic return typing (`Assigner.Typing.DYNAMIC`).
