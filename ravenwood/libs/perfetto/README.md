# Perfetto Trace Verification on Ravenwood

This directory contains helper libraries and tools to enable **Perfetto trace verification** within Ravenwood hostside tests.

It allows developers to write tests that verify that expected Perfetto trace events are correctly emitted by Android framework code when running on Ravenwood.

## Overview

When running tests on Ravenwood, we often want to ensure that instrumentation (like `Trace.traceBegin`/`end` or custom Perfetto trace points) is working correctly. This library provides an in-process way to:
1. Capture Perfetto traces during a test execution.
2. Parse the resulting trace bytes using the native Perfetto `trace_processor`.
3. Run SQL queries (PerfettoSQL) against the captured trace to assert the presence and properties of trace events.

## How it Works on Ravenwood

1.  **In-Process Tracing**: Ravenwood tests can use `PerfettoTrace.Session` to start and stop tracing. Because Ravenwood runs on the host JVM, this tracing happens in-process.
2.  **Trace Processor JNI**: This directory builds a JNI library (`libperfetto_trace_processor_jni`) that wraps the native Perfetto `trace_processor` C++ library.
3.  **Java Helpers**: The `RavenwoodPerfettoHelper` Java library provides Java APIs (`TraceProcessor`, `QueryResult`, `RavenwoodPerfettoTraceVerifier`) to interact with the native trace processor.
4.  **Verification**: Tests can use `RavenwoodPerfettoTraceVerifier.assertQueryEquals` to easily run a SQL query on the captured trace and compare the result against an expected CSV format.

## Key Components

*   `libperfetto_trace_processor_jni` (Native Library): JNI glue code wrapping Perfetto's `trace_processor`.
*   `RavenwoodPerfettoHelper` (Java Library): Contains the helper classes:
    *   `TraceProcessor`: Java binding to the native trace processor.
    *   `QueryResult`: Cursor to iterate over query results.
    *   `RavenwoodPerfettoTraceVerifier`: High-level utility for assertions.

## Usage Example

```java
import com.android.internal.dev.perfetto.sdk.PerfettoTrace;
import com.android.ravenwood.perfetto.RavenwoodPerfettoTraceVerifier;

// 1. Define trace configuration (example)
final TraceConfig config = TraceConfig.newBuilder()
        .addBuffers(BufferConfig.newBuilder().setSizeKb(1024).build())
        .addDataSources(DataSource.newBuilder()
                .setConfig(DataSourceConfig.newBuilder()
                        .setName("track_event")
                        .build())
                .build())
        .build();

// 2. Start a tracing session (in-process)
try (var session = new PerfettoTrace.Session(true, config.toByteArray())) {
    
    // 3. Run the code under test that emits traces
    PerfettoTrace.instant(myCategory, "my_event").emit();

    // 4. Close the session to stop tracing and get trace bytes
    byte[] traceBytes = session.close();

    // 5. Verify the trace using SQL
    RavenwoodPerfettoTraceVerifier.assertQueryEquals(traceBytes,
            "SELECT name FROM slice WHERE category = 'my_category' ORDER BY ts;",
            """
            "name"
            "my_event"
            """);
}
```

## FAQ

### Is this JNI code required for normal framework execution on Ravenwood?
No. The `TraceProcessor` and `RavenwoodPerfettoTraceVerifier` are strictly for trace verification in tests. They allow tests to parse captured traces and run SQL queries against them.

### Will existing framework code start tracing automatically?
No. Tracing only occurs if a test explicitly starts a `PerfettoTrace.Session`.

### Where are the traces written?
In the in-process mode, traces are written to an in-memory buffer. The Java `Session.close()` method returns this buffer as a `byte[]`. It is not written to disk unless the test explicitly calls `RavenwoodPerfettoTraceVerifier.dumpTrace()`.
