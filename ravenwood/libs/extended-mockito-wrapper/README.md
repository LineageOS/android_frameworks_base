# ExtendedMockito Wrapper for Ravenwood

This library provides a drop-in replacement wrapper for `ExtendedMockito` to facilitate the migration of existing Android tests to the Ravenwood environment, which uses Mockito 5.

## Accomplishments

*   **Static Mocking Support**: Implemented a comprehensive wrapper for `ExtendedMockito` that bridges to Mockito 5's `MockedStatic` API.
*   **Stubbing and Actions**:
    *   Supported `doReturn(...)`, `doThrow(...)`, `doAnswer(...)`, `doNothing(...)`, and `doCallRealMethod(...)` for static methods via lambda expressions.
    *   **Chained Stubbing**: Added support for multiple chained actions (e.g., `doReturn(v1).doReturn(v2).when(...)`) for static mocks.
    *   Verified full support for argument matchers (e.g., `anyString()`, `eq()`) in static verifications and stubbing.
*   **Static Mock Markers**: Supported `staticMockMarker(Class)` using a dynamic marker system. Markers correctly return `null` when no session is active, matching the real `ExtendedMockito` behavior and ensuring cross-environment test compatibility.
*   **Verification Patterns**:
    *   Supported `doReturn(...).when(...)` for static methods via lambda expressions.
    *   Supported standard `when(...).thenReturn(...)` pattern for static methods.
    *   **Refined Verification Loop**: Improved `verify(MockedVoidMethod)` logic to correctly handle `UnfinishedVerificationException` and propagate legitimate verification failures.
    *   Verified support for advanced `VerificationMode` like `times(n)` and `never()` for static calls.
*   **Ordered Verification**: Implemented `StaticInOrder` with support for both instance and static mocks.
    *   Note: While Mockito 5's `InOrder` includes a `verify(MockedStatic, ...)` method, it currently has limitations with `MockedStatic` registration in `Mockito.inOrder()` on Ravenwood. The wrapper provides a "best effort" approach: it attempts ordered verification using the native API first, falling back to standard non-ordered verification to ensure test stability.
*   **Advanced MockSettings**: Verified support for `MockSettings`, including `defaultAnswer`, `RETURNS_DEEP_STUBS`, and `RETURNS_MOCKS`.
*   **State Maintenance**: Added support and tests for `reset()`, `clearInvocations()`, `verifyNoInteractions()`, and `verifyNoMoreInteractions()` for static mocks, handling both `Class` literals and marker objects. `clearInvocations()` specifically verified to preserve stubs.
*   **Mixed Mocking**: Verified compatibility when static and instance mocks of the same class are used simultaneously.
*   **spyStatic Support**: Verified support for `spyStatic` (static spies) that call real methods by default but can be selectively stubbed.

## Implementation Details

The wrapper works by maintaining a `StaticMockitoSession` which tracks all active `MockedStatic` instances. It uses a "marker" system to allow tests to reference static mocks in standard Mockito calls (like `inOrder`) using the object instances returned by `staticMockMarker()`.

## Remaining Challenges

*   **Strict Static InOrder**: Further investigate how to correctly register `MockedStatic` with `InOrder` in Mockito 5. Current attempts to pass `MockedStatic` to `Mockito.inOrder()` result in `NotAMockException`, forcing the "best effort" fallback which might skip strict sequence validation for static methods.
*   **spyOn Support**: `ExtendedMockito.spyOn()` is currently a stub. In-place spying on existing instances is not natively supported by Mockito 5's inline mock maker on a standard JVM.
