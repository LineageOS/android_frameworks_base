# Ravenrunner

`ravenrunner` is a fast, parallel host-side test runner designed specifically for Android Ravenwood tests. It offers a significant speedup over traditional Tradefed/atest runs by executing **each test class in a separate, isolated JVM subprocess** in parallel, while maintaining clean, real-time colored progress logs and capturing isolated subprocess logs.

> [!IMPORTANT]
> **Local Development Only**: `ravenrunner` is designed strictly for **local execution** to speed up your inner development loop. It is not intended to replace presubmit or CI testing.
>
> **Isolation Warning**: Because `ravenrunner` executes each test class in a *separate process*, it provides **much better isolation** than Tradefed or `atest` (which typically run multiple test classes within a single JVM session).
> *   **Risk**: A test suite that passes perfectly on `ravenrunner` **might fail when run via `atest` or Tradefed** if your test classes accidentally rely on shared static state or fail to clean up resources.
> *   **Recommendation**: Always perform a final verification run using `atest` before uploading your changes to Gerrit.
>
> **Performance Note**: Spawning a new JVM process for each test class incurs startup overhead. As a result, running `ravenrunner` sequentially (`--sharding 1`) is **slower** than `atest`. To realize the speed benefits, `ravenrunner` runs tests in parallel by default (`--sharding` defaults to `min(Runtime.getRuntime().availableProcessors(), 20)`). You can also customize the number of parallel threads with `--sharding <N>` (e.g., `--sharding 8`).

## Key Features

*   **Process Isolation & Reuse**: By default executes test classes in worker subprocesses that are reused across test classes within the same module (`--process-reuse` default) to minimize JVM startup overhead while preserving module-level isolation. You can specify `--no-process-reuse` to spawn a completely fresh JVM subprocess per test class if strict class-level isolation is required.
*   **Parallel Execution (Sharding)**: Run multiple test classes concurrently using a configurable number of threads (`--sharding`). **Essential for performance**, as parallel execution overcomes the JVM startup overhead of per-class isolation.
*   **JUnit 3/4 Support**: Automatically discovers and runs both JUnit 3 and JUnit 4 tests within a test JAR.
*   **Target Filtering**: Supports running specific packages, classes, or even specific methods using the `MODULE[:PACKAGE_OR_CLASS[#METHOD]]` syntax.
*   **Robust Crash Detection**: Automatically detects JVM crashes in test subprocesses and highlights them in red, pointing directly to the log.
*   **Isolated Logging**: Subprocess output (stdout/stderr) for each test class is captured in a dedicated log file under a unique run directory.
*   **Smart Coloring**:
    *   Real-time progress indicators (STARTED, PASSED, FAILED, SKIPPED) are colored for readability.
    *   Class summaries color-code outcomes, including highlighting zero-count labels in gray to emphasize non-zero results.
    *   Supports automatic terminal detection (disabling colors when redirected to a file or pipe) and manual overrides (`--colors` / `--no-colors`).
*   **Bash Completion**: Built-in shell autocompletion support for options and test module names.

## Installation & Setup

`ravenrunner` is built as part of the Android platform host tools.

To build `ravenrunner`:
```bash
m ravenrunner
```

To enable bash completion, add the following to your `~/.bashrc`:
```bash
source <(ravenrunner --bash-completion)
```

## Usage

```
ravenrunner [OPTIONS] TEST-MODULE[:PACKAGE_OR_CLASS[#METHOD]] [TEST-MODULE ...]
```


### Options

*   `--sharding NUMBER`           Number of parallel shards (threads) to use. Default is min(Runtime.getRuntime().availableProcessors(), 20).
*   `--process-reuse`             Reuse worker subprocesses across test classes within the same module (enabled by default).
*   `--no-process-reuse`          Disable reusing worker subprocesses across test classes within the same module.
*   `--summary-only`              Print only the sorted final summary lines without real-time logs, headers, footers, colors, or progress bar.
*   `--class-timeout SECONDS`     Timeout for each test class in seconds. Default is 300 (5 minutes). Can also be set via `RAVENRUNNER_CLASS_TIMEOUT` environment variable.
*   `--show-log-path`             Append the log file path to each class summary line.
*   `--color`, `--colors`         Force enable colored output (even when redirected).
*   `--no-color`, `--no-colors`   Force disable colored output.
*   `--progress`                  Force enable advanced terminal progress bar (only in terminal).
*   `--no-progress`               Force disable advanced terminal progress bar.
*   `-t`, `--test`                Test only: Skip building target modules.
*   `-b`, `--build`               Build only: Skip running tests after build.
*   `--no-build-ravenwood-runtime` Skip building 'ravenwood-runtime' framework libraries.
*   `-h`, `--help`                Show the help message and exit.
*   `--bash-completion`           Print the bash completion script and exit.


### Examples

Run a whole test module with default settings:
```bash
ravenrunner RavenwoodMinimumTest
```

Run all test classes in a package (subpackages included):
```bash
ravenrunner FrameworksCoreTestsRavenwood:android.view.autofill
```

Run a test module with 4 parallel threads and show log paths:
```bash
ravenrunner --sharding 4 --show-log-path RavenwoodCoreTest
```

Run a specific test class:
```bash
ravenrunner RavenwoodBivalentTest:com.android.ravenwoodtest.bivalenttest.RavenwoodJniTest
```

Run a specific test method:
```bash
ravenrunner RavenwoodBivalentTest:com.android.ravenwoodtest.bivalenttest.RavenwoodJniTest#testNativeMethod
```

## Development & Testing

`ravenrunner` includes a comprehensive integration and golden test suite located at `test/manual/ravenrunner-tests.sh`.

> [!IMPORTANT]
> **VERY IMPORTANT RULE**: After making any changes, always run `RAVENRUNNER-PRESUBMIT.sh` in this directory to make sure all the tests pass!
>
> **No Concurrent Execution**: `RAVENRUNNER-PRESUBMIT.sh` and `ravenrunner-tests.sh` invoke Soong (`m`) internally to build test artifacts. Soong uses output directory locks (`out/.lock`) and does not support concurrent execution. **Never run multiple instances of these test scripts concurrently.** `ravenrunner-tests.sh` may also delete build artifacts, whcih would affect other instances.
>
> To run the integration tests:
> ```bash
> [THIS_DIRECTORY]/RAVENRUNNER-PRESUBMIT.sh
> ```
>
> If your changes intentionally and correctly modify the output of `ravenrunner`, you must update the golden reference file using the `-u` flag:
> **THEN MAKE SURE TO CHECK THE DIFF OF THE GOLDEN FILE AND ALL THE CHANGES ACTUALLY MAKE SENSE**  
> ```bash
> $ANDROID_BUILD_TOP/frameworks/base/ravenwood/tools/ravenrunner/test/manual/ravenrunner-tests.sh -u
> ```
>
> **CRITICAL**: Never commit or upload changes to `ravenrunner` unless the integration tests pass 100% cleanly!

## Adding new tests

- For all changes you make, make sure you add tests in one (or more) of the tests executed in `RAVENRUNNER-PRESUBMIT.sh`.  
