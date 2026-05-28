# Supporting `ExtendedMockito.spyOn()` via Mockito Internals (Mode 1 - WORKING)

## Executive Summary
We have explored the feasibility of supporting `ExtendedMockito.spyOn()` (in-place spying) in the Ravenwood environment (which uses Mockito 5 on a standard JVM).
While Mockito 5's inline mock maker does not natively support in-place spying on existing instances (it normally creates a new instance and copies fields), we have found that **it is possible to support it by leveraging reflection to interact with Mockito 5's internal state**.

We have implemented and verified a solution that successfully registers an existing object as a spy in Mockito 5's internal tracking, enabling full support for `spyOn()` without requiring a custom Java agent or modifying Mockito itself. This is the **only working implementation** on Ravenwood at runtime.

---

## Detailed Findings

### 1. The Challenge with Mockito 5
On standard JVMs, Mockito 5 uses an `inline` mock maker (based on ByteBuddy) to mock final classes and methods.
When creating a spy using `Mockito.spy(T object)`, Mockito:
1. Instruments the class of `object` (if not already instrumented) to intercept method calls.
2. Creates a *new* instance of the class (often using Objenesis to bypass constructors).
3. Copies fields from the original `object` to the new spy instance.
4. Registers the *new* instance in its internal `mocks` map.

The original `object` remains unaffected and does not behave as a mock.
`ExtendedMockito.spyOn(T object)` (used on devices via Dexmaker) requires the *existing* object to become a spy in-place.

### 2. How Dexmaker Supports `spyOn()`
Dexmaker's `ExtendedMockito.spyOn(T)` works by setting a thread-local flag `onSpyInProgressInstance` with the target object, and then calling `Mockito.spy(T)`.
Dexmaker's custom mock maker detects this flag and, instead of creating a new instance, registers the target object itself in its internal tracking.

### 3. Working Solution for Ravenwood (Mockito 5)
We achieve the same result in Mockito 5 by manually performing the registration steps that Mockito's mock maker would normally do, using reflection to access Mockito's internals.

The key components of Mockito 5's inline mock maker (`InlineDelegateByteBuddyMockMaker`) are:
- **Class Instrumentation**: Triggered by `createMockType(MockCreationSettings)`. It retransforms the class bytecode to inject advice into methods.
- **Mock Tracking**: A `WeakConcurrentMap<Object, MockMethodInterceptor> mocks` that associates mock/spy instances with their interceptors.
- **Method Interception**: Intercepted methods check if `mocks` contains the instance. If so, they delegate to the `MockMethodInterceptor`.

To make an existing object `toSpy` a spy in-place, we:
1. **Trigger Instrumentation**: Call `MockMaker.createMockType()` for `toSpy.getClass()` to ensure its methods are instrumented.
2. **Create Mock State**:
   - Build `MockCreationSettings` with `defaultAnswer(CALLS_REAL_METHODS)`.
   - Create a `MockHandler` using `MockHandlerFactory`.
   - Create a `MockMethodInterceptor` with the handler and settings.
3. **Register Instance**: Inject `toSpy` and the `MockMethodInterceptor` into `InlineDelegateByteBuddyMockMaker`'s `mocks` map via reflection.

Once registered, any method call on `toSpy` will be intercepted by Mockito's advice, which will find `toSpy` in the `mocks` map and delegate to the interceptor. Since the default answer is `CALLS_REAL_METHODS`, it will behave as a spy (calling real methods unless stubbed).

---

## Implementation Details

Here is the implementation of `spyOnWithMockitoInternals` that is integrated into `ExtendedMockito.java` in the wrapper:

```java
    private static void spyOnWithMockitoInternals(Object toSpy) {
        if (toSpy == null) {
            throw new IllegalArgumentException("Object to spy on cannot be null");
        }
        Class<?> clazz = toSpy.getClass();
        try {
            // 1. Build settings for spy (calls real methods by default)
            org.mockito.internal.creation.MockSettingsImpl<?> settings =
                    (org.mockito.internal.creation.MockSettingsImpl<?>) Mockito.withSettings()
                            .defaultAnswer(Mockito.CALLS_REAL_METHODS);
            org.mockito.mock.MockCreationSettings<?> validatedSettings = settings.build(clazz);

            // 2. Get MockMaker and trigger class instrumentation
            Class<?> pluginsClass = Class.forName(
                    "org.mockito.internal.configuration.plugins.Plugins");
            java.lang.reflect.Method getMockMakerMethod = pluginsClass.getMethod("getMockMaker");
            Object mockMaker = getMockMakerMethod.invoke(null);

            if (mockMaker.getClass().getName().equals(
                    "org.mockito.internal.creation.bytebuddy.InlineByteBuddyMockMaker")) {
                
                java.lang.reflect.Method createMockTypeMethod = mockMaker.getClass().getMethod(
                        "createMockType", org.mockito.mock.MockCreationSettings.class);
                createMockTypeMethod.invoke(mockMaker, validatedSettings);

                // 3. Create handler and interceptor
                org.mockito.invocation.MockHandler<?> handler
                        = org.mockito.internal.handler.MockHandlerFactory
                        .createMockHandler(validatedSettings);
                org.mockito.internal.creation.bytebuddy.MockMethodInterceptor interceptor =
                        new org.mockito.internal.creation.bytebuddy.MockMethodInterceptor(
                                handler, validatedSettings);

                // 4. Get 'mocks' map from delegate
                java.lang.reflect.Field delegateField = mockMaker.getClass().getDeclaredField(
                        "inlineDelegateByteBuddyMockMaker");
                delegateField.setAccessible(true);
                Object delegate = delegateField.get(mockMaker);

                java.lang.reflect.Field mocksField = delegate.getClass().getDeclaredField("mocks");
                mocksField.setAccessible(true);
                Object mocksMap = mocksField.get(delegate);

                // 5. Put toSpy into mocks map
                java.lang.reflect.Method putMethod = mocksMap.getClass().getMethod(
                        "put", Object.class, Object.class);
                putMethod.invoke(mocksMap, toSpy, interceptor);
            } else {
                throw new UnsupportedOperationException(
                        "spyOn is only supported with InlineByteBuddyMockMaker");
            }
        } catch (Exception e) {
            throw new RuntimeException("Failed to spy on " + clazz.getName(), e);
        }
    }
```
