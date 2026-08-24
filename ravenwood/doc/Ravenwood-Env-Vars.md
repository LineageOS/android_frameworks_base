# Ravenwood Runtime Environment Variables Guide

*Last update: 2026-06-25*

This document provides a comprehensive list of environment variables used by the Ravenwood runtime (`frameworks/base/ravenwood/runtime`) and the Ravenwood test runner script (`frameworks/base/ravenwood/scripts/run-ravenwood-tests.sh`).

These variables allow developers and core team members to configure, debug, and optimize the Ravenwood testing environment.

## Per-Module Override Mechanism

Most (but not all) Ravenwood environment variables support a **per-test-module override**.
When the runtime looks for a variable `RAVENWOOD_FOO`, it first checks for:
`RAVENWOOD_FOO_[TEST_MODULE_NAME]`

If that module-specific variable is set, its value is used. Otherwise, it falls back to the global `RAVENWOOD_FOO` variable, and finally to the default value.

*Example:*
Setting `RAVENWOOD_HIDE_DISABLED_TESTS_RavenwoodCoreTest=0` ensures that disabled tests are not hidden specifically for the `RavenwoodCoreTest` module, even if `RAVENWOOD_HIDE_DISABLED_TESTS=1` is set globally.

---

## Summary of Environment Variables

| Environment Variable | Type | Default | `run-ravenwood-tests.sh` Flag | Description |
| :--- | :--- | :--- | :--- | :--- |
| [RAVENWOOD_ALLOW_ANY_SYSPROP_READ](#ravenwood_allow_any_sysprop_read) | Boolean | Unset (false) | None | Allows unrestricted system property reads. |
| [RAVENWOOD_ANDROID_LOG_TAGS](#ravenwood_android_log_tags) | String | Unset | `--logcat-[level]` | Sets logcat filter (prefixed to avoid host conflict).|
| [RAVENWOOD_BUGREPORT_DIR](#ravenwood_bugreport_dir) | String (Path) | Temp Dir | None (Script sets default) | Directory to save bugreports. |
| [RAVENWOOD_DIE_TIMEOUT_SECONDS](#ravenwood_die_timeout_seconds) | Integer | `3600` (1h) | `-I`, `--impatient` (sets to 30, 20, 10, or 5) | Timeout to crash process of stuck tests. |
| [RAVENWOOD_DUMP_ACTIVITY_ON_RESUME](#ravenwood_dump_activity_on_resume) | Boolean | Unset (false) | None | Dumps activity state on resume. |
| [RAVENWOOD_DUMP_PROPERTIES](#ravenwood_dump_properties) | Boolean | Unset (false) | None | Dumps JNI/System properties on startup. |
| [RAVENWOOD_DUMP_TESTS_ONLY](#ravenwood_dump_tests_only) | Boolean | Unset (false) | `-P`, `--dump-tests-only` | Skips test execution to only dump test names. |
| [RAVENWOOD_DUMP_TIMEOUT_SECONDS](#ravenwood_dump_timeout_seconds) | Integer | `4` | None | Timeout for main thread dump() calls. |
| [RAVENWOOD_ENABLE_EXP_API](#ravenwood_enable_exp_api) | Integer | Module-dependent | `-E`, `--no-experimental` | Enables experimental APIs. |
| [RAVENWOOD_FILTER_REGEX](#ravenwood_filter_regex) | String (Regex) | Unset | `-F`, `--filter-re` | Filters which tests to run. |
| [RAVENWOOD_HIDE_DISABLED_TESTS](#ravenwood_hide_disabled_tests) | Boolean | Unset (false) | `-c` (sets to 1), `-R`/`-S` (sets to 0) | Hides `@DisabledOnRavenwood` tests from output. |
| [RAVENWOOD_LOG_EXP_API](#ravenwood_log_exp_api) | Integer | `0` | None | Logs calls to experimental APIs if >= 1. |
| [RAVENWOOD_LOG_EXP_API_CUTOFF](#ravenwood_log_exp_api_cutoff) | Integer | `Int.MAX_VALUE` | None | Max experimental API call logs per method. |
| [RAVENWOOD_LOG_FLUSH_MODE](#ravenwood_log_flush_mode) | Integer | `1` | None | Controls log flushing (set to 2 to force). |
| [RAVENWOOD_LOG_OUT](#ravenwood_log_out) | String | Unset | `-l`, `--live-log` / `-T`, `--no-live-log` | Redirects stdout/stderr. |
| [RAVENWOOD_MAX_ALLOWED_WARNINGS](#ravenwood_max_allowed_warnings) | Integer | `10000` | `-W`, `--max-warnings` | Max warnings allowed before crashing. |
| [RAVENWOOD_MAX_BUGREPORTS_PER_TEST](#ravenwood_max_bugreports_per_test) | Integer | `1` | None | Max bugreports allowed per test method. |
| [RAVENWOOD_MAX_TEST_ALLOWED_WARNINGS](#ravenwood_max_test_allowed_warnings) | Integer | `10` | `--max-test-warnings` | Max warnings per test before crashing. |
| [RAVENWOOD_METHOD_DUMP_REASON_FILTER](#ravenwood_method_dump_reason_filter) | String (Regex) | Unset | None | Filters generated called-methods policy file. |
| [RAVENWOOD_METHOD_LOG_FILTER](#ravenwood_method_log_filter) | String (Regex) | Unset | None | Filters logged methods. |
| [RAVENWOOD_METHOD_LOG_MODE](#ravenwood_method_log_mode) | String | Unset | None | Controls method call logger mode ("all", "0"). |
| [RAVENWOOD_METHOD_TRACE_LOG](#ravenwood_method_trace_log) | Integer | `2` (Exit) | None | Controls method trace log level (0-3). |
| [RAVENWOOD_REPORT_DISABLED_TESTS_AS_SKIP](#ravenwood_report_disabled_tests_as_skip) | Boolean | Unset (false) | `-S`, `--run-disabled-as-skip` | Reports failed disabled tests as "skip". |
| [RAVENWOOD_RUN_DISABLED_TESTS](#ravenwood_run_disabled_tests) | Integer | Unset (0) | `-R`, `-S`, `-X` | Controls execution of disabled tests. |
| [RAVENWOOD_SHOW_PENDING_MESSAGE_MAX](#ravenwood_show_pending_message_max) | Integer | `10` | None | Max pending messages to show on dump. |
| [RAVENWOOD_SHOW_PENDING_MESSAGE_POSTERS](#ravenwood_show_pending_message_posters) | Boolean | Unset (false) | None | Prints looper pending message posters on dump. |
| [RAVENWOOD_SKIP_BAD_TESTS](#ravenwood_skip_bad_tests) | Boolean | Unset (false) | `--skip-bad-tests` / `--presubmit` | Skips known bad tests from known-bad-tests file. |
| [RAVENWOOD_SKIP_EXPECTED_FAILURE_STACK](#ravenwood_skip_expected_failure_stack) | Boolean | Unset (false) | `--skip-expected-failure-stack` | Skips stack traces for expected failures. |
| [RAVENWOOD_EXCLUDE_LARGE_TESTS](#ravenwood_exclude_large_tests) | Boolean | Unset (false) | `-L`, `--exclude-large` / `-s`, `--smoke` | Excludes `@LargeTest` and `:large` tests. |
| [RAVENWOOD_EXCLUDE_FLAKY_TESTS](#ravenwood_exclude_flaky_tests) | Boolean | Unset (false) | None (Script always sets) | Excludes `@FlakyTest` tests. |
| [RAVENWOOD_SLOW_TIMEOUT_SECONDS](#ravenwood_slow_timeout_seconds) | Integer | `10` | `-I`, `--impatient` (sets to 40, 30, 20, or 10) | Timeout to dump stacks of slow tests. |
| [RAVENWOOD_SYSPROP_OVERRIDE](#ravenwood_sysprop_override) | Array (`key=val`) | Unset | None | Overrides default system properties. |
| [RAVENWOOD_TEST_ENABLEMENT_POLICY](#ravenwood_test_enablement_policy) | Array (Paths) | Unset | None (Script sets defaults) | Paths to enablement policy files. |
| [RAVENWOOD_VERBOSE](#ravenwood_verbose) | Boolean | Unset (false) | None | Enables verbose logging in the runtime. |

---

## Detailed Variable Descriptions

### RAVENWOOD_ALLOW_ANY_SYSPROP_READ
*   **Purpose**: By default, Ravenwood restricts which system properties can be read by tests to ensure consistency with the device environment and prevent host-leakage. Enabling this variable bypasses these security and consistency restrictions, allowing the test to read *any* system property.
*   **Values**: `1` (allow all reads), `0` or unset (enforce restrictions).
*   **Script Integration**: None.

### RAVENWOOD_ANDROID_LOG_TAGS
*   **Purpose**: Configures the logcat logging levels within the Ravenwood environment. It mirrors the standard Android `ANDROID_LOG_TAGS` environment variable but is prefixed to prevent affecting the host machine's global environment variables.
*   **Values**: Standard Android logcat filter spec (e.g., `*:V` for all verbose, `MyTag:D *:W` for MyTag at debug and others at warning).
*   **Script Integration**: Maps to the following script flags:
    *   `--logcat-error` sets to `*:E`
    *   `--logcat-warn` sets to `*:W`
    *   `--logcat-info` sets to `*:I`
    *   `--logcat-debug` sets to `*:D`
    *   `--logcat-verbose` sets to `*:V`

### RAVENWOOD_BUGREPORT_DIR
*   **Purpose**: Specifies the directory where Ravenwood should save "bugreports" (which currently consist of thread stack dumps generated when tests timeout or hang).
*   **Values**: A valid directory path on the host.
*   **Script Integration**: The test runner script automatically initializes this to `/tmp/ravenwood-bugreports/[TIMESTAMP]` for every run.

### RAVENWOOD_DIE_TIMEOUT_SECONDS
*   **Purpose**: A hard safety timeout for stuck tests. If a single test method takes longer than this duration, the Ravenwood runtime will dump the stack traces of all threads to the log and then **forcibly crash the JVM process**. This prevents hung tests from blocking CI/CD pipelines indefinitely.
*   **Values**: Integer representing seconds. Default is `3600` (1 hour). Disabled if a debugger is attached to the test process.
*   **Script Integration**: Shortened by the `-I` / `--impatient` flag:
    *   Single `-I` sets it to `30` seconds.
    *   Double `-II` sets it to `20` seconds.
    *   Triple `-III` sets it to `10` seconds.
    *   Quadruple `-IIII` sets it to `5` seconds.

### RAVENWOOD_DUMP_ACTIVITY_ON_RESUME
*   **Purpose**: Used when testing App/Activity behavior. If enabled, the runtime will automatically dump the state of the activity to the log whenever an activity reaches the "resumed" state under the `RavenwoodActivityDriver`.
*   **Values**: `1` (enable), `0` or unset (disable).
*   **Script Integration**: None.

### RAVENWOOD_DUMP_PROPERTIES
*   **Purpose**: If enabled, the Ravenwood native runtime initializer will dump all Java system properties and JNI-configured environment variables to the log during startup. This is highly useful for debugging environment setup issues.
*   **Values**: `1` (enable), `0` or unset (disable).
*   **Script Integration**: None.

### RAVENWOOD_DUMP_TESTS_ONLY
*   **Purpose**: Instructs the Ravenwood JUnit runner to skip the actual execution of all test methods, while still keeping the test classes enabled. This is used to quickly dump the list of all available test names.
*   **Values**: `1` (enable dumping only), `0` or unset (run tests normally).
*   **Script Integration**: `-P` / `--dump-tests-only` sets it to `1`.

### RAVENWOOD_DUMP_TIMEOUT_SECONDS
*   **Purpose**: The timeout duration allowed when the runtime calls a `dump()` method on a service or component from the main thread.
*   **Values**: Integer representing seconds. Default is `4` seconds.
*   **Script Integration**: None.


### RAVENWOOD_ENABLE_EXP_API
*   **Purpose**: Controls whether "Experimental" Ravenwood APIs (APIs that are not yet fully stabilized or officially supported for general use) are enabled for the running test.
*   **Values**: `1` (enable), `0` (disable).
*   **Default**: Enabled by default only for specific test modules listed in `frameworks/base/ravenwood/texts/experimental-api-allowed-tests.txt`.
*   **Script Integration**: `-E` / `--no-experimental` prevents the script from auto-enabling experimental APIs for the allowed modules.
*   **Note**: Typically configured per-module using the suffix, e.g., `RAVENWOOD_ENABLE_EXP_API_CtsViewTestCasesRavenwood_exp=1`.

### RAVENWOOD_FILTER_REGEX
*   **Purpose**: Specifies a regular expression filter to control which test classes or individual test methods are executed.
*   **Values**: A case-insensitive regular expression matched against `ClassName#MethodName`.
*   **Script Integration**: `-F` / `--filter-re REGEX` sets this variable.

### RAVENWOOD_HIDE_DISABLED_TESTS
*   **Purpose**: If enabled, tests annotated with `@DisabledOnRavenwood` will be completely hidden from the console log and the final `atest`/Tradefed output, presenting a "cleaner" result.
*   **Values**: `1` (hide), `0` (show).
*   **Script Integration**: `-c` / `--clean-output` sets it to `1`. The run flags `-R` and `-S` explicitly set it to `0` so that you can see the disabled tests you are intentionally running.

### RAVENWOOD_LOG_EXP_API
*   **Purpose**: If set to `1` or higher, the runtime will log every invocation of an "Experimental" Ravenwood API. This helps the core team identify which experimental APIs are being heavily used.
*   **Values**: `1` (enable logging), `0` or unset (disable).
*   **Script Integration**: None.

### RAVENWOOD_LOG_EXP_API_CUTOFF
*   **Purpose**: To prevent log flooding when a test calls an experimental API in a tight loop, this variable sets a threshold. Once a specific experimental method has been logged this many times, further logs for it are suppressed.
*   **Values**: Integer. Default is `Integer.MAX_VALUE` (no cutoff).
*   **Script Integration**: None.

### RAVENWOOD_LOG_FLUSH_MODE
*   **Purpose**: Controls how aggressively Ravenwood flushes its log buffers.
*   **Values**:
    *   `1` (default): Standard buffered flushing.
    *   `2`: Forces immediate flushing after every log write. Useful when debugging crashes where logs might otherwise be lost in the buffer.
*   **Script Integration**: None.

### RAVENWOOD_LOG_OUT
*   **Purpose**: Redirects the standard output (`stdout`) and standard error (`stderr`) of the Ravenwood process.
*   **Values**:
    *   `[file_path]`: Redirects output to the specified file.
    *   `-`: Special live-logging mode. The runtime will attempt to find the process ID of the parent `atest` command and redirect output directly to `atest`'s terminal, bypassing Tradefed's output capture.
*   **Script Integration**: `-l` / `--live-log` sets it to `-`. `-T` / `--no-live-log` unsets it.

### RAVENWOOD_MAX_ALLOWED_WARNINGS
*   **Purpose**: Sets a global limit on the number of warnings (e.g., about unsupported API calls) allowed during the entire test suite run. If the warning count exceeds this limit, the Ravenwood process will crash.
*   **Values**: Integer. Default is `10000`.
*   **Script Integration**: `-W` / `--max-warnings LIMIT` sets this variable.

### RAVENWOOD_MAX_BUGREPORTS_PER_TEST
*   **Purpose**: Limits the number of bugreports (thread stack dumps) captured during a single test method execution. This prevents a failing or hanging test from generating excessive bugreports and filling up disk space.
*   **Values**: Integer. Default is `1`.
*   **Behavior**: The limit is only enforced during active test method execution. If a bugreport is requested with a JVM crash trigger (e.g., when `RAVENWOOD_DIE_TIMEOUT_SECONDS` expires), the limit is bypassed to ensure the final diagnostic stack dump is recorded.
*   **Script Integration**: None.

### RAVENWOOD_MAX_TEST_ALLOWED_WARNINGS
*   **Purpose**: Sets a limit on the number of warnings allowed within a *single* test method. If a single test generates more than this number of warnings, the process will crash. This prevents a single poorly-behaved test from spamming the results.
*   **Values**: Integer. Default is `10`.
*   **Script Integration**: `--max-test-warnings LIMIT` sets this variable.

### RAVENWOOD_METHOD_DUMP_REASON_FILTER
*   **Purpose**: Used in conjunction with the method call logger. When the runtime generates the policy dump file (`/tmp/ravenwood-called-methods.txt`), this regex filters which methods are included based on the "reason" string provided by HostStubGen.
*   **Values**: A regular expression.
*   **Script Integration**: None.

### RAVENWOOD_METHOD_LOG_FILTER
*   **Purpose**: Filters which method calls are logged when `RAVENWOOD_METHOD_LOG_MODE` is enabled.
*   **Values**: A regular expression matched against `ClassName#MethodName`.
*   **Script Integration**: None.

### RAVENWOOD_METHOD_LOG_MODE
*   **Purpose**: Controls the low-level framework method call logger. This logger tracks every framework method entry/exit to help the core team analyze test coverage and routing.
*   **Values**:
    *   `"all"`: Log all framework method calls.
    *   `"0"`: Disable method logging.
    *   Unset (default): Standard default logging.
*   **Script Integration**: None.

### RAVENWOOD_METHOD_TRACE_LOG
*   **Purpose**: Configures the verbosity of method trace logs when method entry/exit hooks are active.
*   **Values**:
    *   `0`: Suppress all trace logs.
    *   `1`: Log method entry only.
    *   `2` (default): Log both method entry and exit.
    *   `3`: Log method entry, exit, and print a full stack trace.
*   **Script Integration**: None.

### RAVENWOOD_REPORT_DISABLED_TESTS_AS_SKIP
*   **Purpose**: When running disabled tests (via `RAVENWOOD_RUN_DISABLED_TESTS=1`), this determines how test *failures* are reported to JUnit. If true, a failure in a disabled test is reported as "skipped" (so it doesn't fail the overall build), but it is still recorded as a failure in the internal stats file.
*   **Values**: `1` (report as skip), `0` or unset (report as normal failure).
*   **Script Integration**: `-S` / `--run-disabled-as-skip` sets it to `1`.

### RAVENWOOD_RUN_DISABLED_TESTS
*   **Purpose**: Controls whether tests annotated with `@DisabledOnRavenwood` are executed.
*   **Values**:
    *   `0` (or unset): Disabled tests are completely ignored/skipped.
    *   `1`: Disabled tests are executed.
    *   `2`: ONLY disabled tests are executed (all normally enabled tests are skipped).
*   **Script Integration**:
    *   `-R` / `--run-disabled` sets it to `1`.
    *   `-S` / `--run-disabled-as-skip` sets it to `1`.
    *   `-X` / `--only-disabled` sets it to `2`.

### RAVENWOOD_SHOW_PENDING_MESSAGE_MAX
*   **Purpose**: Limits the number of pending Looper/MessageQueue messages that are printed when `RAVENWOOD_SHOW_PENDING_MESSAGE_POSTERS` is active, avoiding log spam.
*   **Values**: Integer. Default is `10`.
*   **Script Integration**: None.

### RAVENWOOD_SHOW_PENDING_MESSAGE_POSTERS
*   **Purpose**: When the runtime dumps state (e.g., during a timeout), enabling this will print detailed information about all pending messages currently posted to Looper message queues.
*   **Values**: `1` (enable), `0` or unset (disable).
*   **Script Integration**: None.

### RAVENWOOD_SKIP_BAD_TESTS
*   **Purpose**: If enabled, tests listed in the known bad tests file (`ravenwood-known-bad-tests.txt`) that have not yet expired will be skipped (marked as disabled).
*   **Values**: `1` (enable skipping bad tests), `0` or unset (do not skip).
*   **Script Integration**: `--skip-bad-tests` sets it to `1`. It is also automatically enabled in `--presubmit`.

### RAVENWOOD_SKIP_EXPECTED_FAILURE_STACK
*   **Purpose**: If a test is annotated/marked as an expected failure, and it indeed fails as expected, enabling this variable will suppress printing its stack trace. This keeps the test output clean of "normal" failure noise.
*   **Values**: `1` (suppress stack trace), `0` or unset (always print stack trace).
*   **Script Integration**: `--skip-expected-failure-stack` sets it to `1`.

### RAVENWOOD_EXCLUDE_LARGE_TESTS
*   **Purpose**: If enabled, the runtime will automatically exclude any tests annotated with `@LargeTest` (both `android.platform` and `androidx.test` versions) or classified as `:large` within the enablement policy files.
*   **Values**: `1` (exclude large tests), `0` or unset (run large tests).
*   **Script Integration**: `-L` / `--exclude-large` sets it to `1`. It is also implicitly set by `-s` / `--smoke`.

### RAVENWOOD_EXCLUDE_FLAKY_TESTS
*   **Purpose**: If enabled, the runtime will automatically exclude any tests annotated with `@FlakyTest` (both `android.platform` and `androidx.test` versions).
*   **Values**: `1` (exclude flaky tests), `0` or unset (run flaky tests).
*   **Script Integration**: The test runner script always sets this to `1` by default to ensure flaky tests are ignored.

### RAVENWOOD_SLOW_TIMEOUT_SECONDS
*   **Purpose**: A soft timeout warning for slow-running tests. If a single test method takes longer than this duration, the Ravenwood runtime will print the stack traces of all threads to the log to help diagnose the slowness, but the test will be allowed to continue running.
*   **Values**: Integer representing seconds. Default is `10` seconds. Disabled if a debugger is attached.
*   **Script Integration**: Shortened by the `-I` / `--impatient` flag:
    *   Single `-I` sets it to `40` seconds.
    *   Double `-II` sets it to `30` seconds.
    *   Triple `-III` sets it to `20` seconds.
    *   Quadruple `-IIII` sets it to `10` seconds.

### RAVENWOOD_SYSPROP_OVERRIDE
*   **Purpose**: Allows developers to inject or override Android system properties (`SystemProperties`) within the Ravenwood test environment.
*   **Values**: A space-separated list of `key=value` pairs.
*   **Example**: `RAVENWOOD_SYSPROP_OVERRIDE="ro.build.type=userdebug ro.debuggable=1"`
*   **Script Integration**: None.

### RAVENWOOD_TEST_ENABLEMENT_POLICY
*   **Purpose**: Specifies the file paths to the enablement policy files. These files contain lists of classes and methods that are allowed to run under Ravenwood.
*   **Values**: A space-separated list of absolute or relative file paths.
*   **Script Integration**: If unset, the test runner script will automatically find and merge all default policy files in the tree.

### RAVENWOOD_VERBOSE
*   **Purpose**: Enables verbose debug logging across the entire Ravenwood runtime and JUnit implementation.
*   **Values**: `1` (enable verbose), `0` or unset (disable).
*   **Script Integration**: None.
