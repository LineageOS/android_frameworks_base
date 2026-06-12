# Ravenwood

Ravenwood is an Android-officially-supported lightweight unit testing environment for Android platform code that runs unit tests on the Linux host side.

Ravenwood’s focus on Android platform use-cases, improved maintainability, and device consistency distinguishes it from Robolectric, which remains a popular choice for app testing.

Internal documentation is available at go/ravenwood.

## Ravenwood Basics

Ravenwood is a testing environment that allows Android device side tests to run on a Linux host on a desktop JVM using Junit.

At a high level, Ravenwood look similar to Robolectric, but the architecture is very different, and is integrated into AOSP (Android Open Source Project), and doesn't use any Robolectric technologies (e.g. no `org.robolectric` code is used.)

Notable differences include:
- Ravenwood does not expose Android APIs (hidden or not) by default. Similar to Android Studio's default host test architecture, by default, the Ravenwood runtime only provides "stub" classes to tests -- all the classes, fields, and methods are available, but all the methods would throw, which allows mocking. Only methods with certain Ravenwood annotations, such as `@RavenwoodKeep`, etc, would be exposed with the original method bodies.

- Ravenwood uses bytecode modification to apply the Ravenwood annotations to build the Android runtime classes, all of which happens at the build time rather than at runtime, using the tool called `hoststubgen`.

- The Ravenwood annotations are defined in `$ANDROID_BUILD_TOP/frameworks/libs/modules-utils/java/android/ravenwood/annotation`. For more information about the annotations, see `$ANDROID_BUILD_TOP/frameworks/base/ravenwood/doc/Ravenwood-API-Annotations.md`.

### Running Ravenwood Tests

Execute Ravenwood tests with `atest`. For example `atest RavenwoodMinimumTest` to run `RavenwoodMinimumTest`. Ravenwood tests are executed purely on the host side, so no Android device needs to be connected to the host PC.

## High-Level Architecture

### Runtime initialization

Ravenwood runtime (see below) is initialized by `RavenwoodAwareTestRunner`, which is injected by the `ravenizer` tool (also see below) as JUnit's `@RunWith` class.

### Ravenwood Runtime

The `runtime/` (`$ANDROID_BUILD_TOP/frameworks/base/ravenwood/runtime`) directory contains the Ravenwood runtime,  which does all the "magic" at runtime -- it initializes the process environment, sets up various framework classes, and runs the tests.

The runtime also includes `*_ravenwood` classes across the Android source tree, which implements "redirect" methods that would replace the original methods only on Ravenwood. (An example is `$ANDROID_BUILD_TOP/frameworks/base/core/java/android/os/Handler.java` and `Handler_ravenwood.java`, which is in the same directory by convention.)

#### Referring To Ravenwood Runtime APIs From Android Code

At build time, the original ("normal") Android code (e.g. `Handler`) is build then the runtime (including `*_ravenwood`) is built, so the normal Android code can't refer to any Ravenwood runtime code.

If you need to call into runtime from normal code, you need to create a bridging redirect method (and class), like the above `Handler` example.
### Build Time Tools

[This section is not relevant if you only write tests on Ravenwood, but if you own Android APIs to expose on Ravenwood, this is how things work underneath.]

The `runtime/` (`$ANDROID_BUILD_TOP/frameworks/base/ravenwood/runtime`) directory contains various tools used at the build time (`hoststubgen` and `ravenizer`), and other tools that help the Ravenwood core developers.

- **`hoststubgen`** (often called "hsg"): This is a tool to apply the Ravenwood annotations on the Android (framework) code, used at the build time. For example, we build Ravenwood `framework-minus-apex.ravenwood`, which is a Ravenwood version of `framework-minus-apex` with `hoststubgen`. (@Android.bp and @Framework.bp contain Soong's `genrule`s to run it).
- **`ravenizer`**: This is very similar to `hoststubgen` -- in fact, it's built on top of the same common code (`tools/common`) -- but used to apply the bytecode modification on the test code. This allows to use the same Ravenwood annotations in tests, but with the following notable differences:
  - Unlike `hoststubgen`, `ravenizer` keeps all the method bodies by default.
  - `ravenizer` rewrites the test classes' `@RunWith` and run all tests with `RavenwoodAwareTestRunner`, which does the necessary initialization of the Ravenwood runtime, and delegates to the original test runner.
- Note, both `hoststubgen` and `ravenizer` are built on top of the same codebase, which is `tools/common`.
- **`ravenhelper`**: Another tool in the `tools/` directory, which contains various subcommands to help the Ravenwood core developers.

### Special text files in `texts/`

Ravenwood uses the text files in `texts/` for various purposes. One of the most important ones is `texts/ravenwood-framework-policies.txt`, which contains directives to `hoststubgen`, which we use when the Ravenwood annotations cannot be used for various reasons.


## Using Ravenwood

TODO(b/494579951) Add more details

### Ravenwood Annotations

See `$ANDROID_BUILD_TOP/frameworks/libs/modules-utils/java/android/ravenwood/annotation`

### Disabling a Test Only On Ravenwood

Often, a Ravenwood test is a "bivelant" test, meaning the same test is configured to be included in an `android_test`,
`android_ravenwood_test`. When a test passes on the device side but not on Ravenwood for some reasons, add
`@android.platform.test.annotations.DisabledOnRavenwood`, optionally with a reason and/or an associated bug number.
Make sure the device side test has `static_libs: ["ravenwood-junit"]`, which contains the annotation.

## Important Notes On Tests in `frameworks/base/ravenwood/tests`

`$ANDROID_BUILD_TOP/frameworks/base/ravenwood/tests/` contains Ravenwood tests for the ravenwood runtime code.

All test classes in this directory MUST be in the `com.android.ravenwoodtest` Java package, rather than a "standard"
runtime such as `android.platform.test.ravenwood`, because `Ravenizer` would skip processing Ravenwood runtime
package names. This means, even when you're adding a unit test to a Ravenwood runtime feature, you can't expose
the target method as package-private; instead you'll have to use `public` with
`@com.android.internal.annotations.VisibleForTesting`.