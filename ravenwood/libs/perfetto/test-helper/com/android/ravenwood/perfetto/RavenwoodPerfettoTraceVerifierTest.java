/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.ravenwood.perfetto;

import static com.google.common.truth.Truth.assertThat;

import com.android.internal.dev.perfetto.sdk.PerfettoTrace;
import com.android.internal.dev.perfetto.sdk.PerfettoTrace.Category;
import com.android.internal.dev.perfetto.sdk.PerfettoTrace.Session;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import perfetto.protos.DataSourceConfigOuterClass.DataSourceConfig;
import perfetto.protos.TraceConfigOuterClass.TraceConfig;
import perfetto.protos.TraceConfigOuterClass.TraceConfig.BufferConfig;
import perfetto.protos.TraceConfigOuterClass.TraceConfig.DataSource;
import perfetto.protos.TrackEventConfigOuterClass.TrackEventConfig;

import java.nio.file.Files;
import java.nio.file.Path;

@RunWith(JUnit4.class)
public final class RavenwoodPerfettoTraceVerifierTest {

    static {
        System.loadLibrary("perfetto_framework_jni");
        PerfettoTrace.registerWithDebugChecks(true);
    }

    private static final String CATEGORY_NAME = "ravenwood-verifier";
    private static final Category sCategory = new Category(CATEGORY_NAME);

    static {
        sCategory.register();
    }

    @Test
    public void runQuery_returnsSliceRows() throws Exception {
        final byte[] traceBytes = captureTrace(() -> {
            PerfettoTrace.instant(sCategory, "warm").emit();
            PerfettoTrace.instant(sCategory, "frame").emit();
            PerfettoTrace.instant(sCategory, "gc").emit();
        });

        final RavenwoodPerfettoTraceVerifier.Result result =
                RavenwoodPerfettoTraceVerifier.runQuery(
                        traceBytes,
                        "SELECT name FROM slice ORDER BY ts;");

        assertThat(result.headers()).containsExactly("name").inOrder();
        assertThat(result.rows()).hasSize(3);
        assertThat(result.rows().get(0)).containsExactly("warm");
        assertThat(result.rows().get(1)).containsExactly("frame");
        assertThat(result.rows().get(2)).containsExactly("gc");
    }

    @Test
    public void assertQueryEquals_matchesDiffTestStyle() throws Exception {
        final byte[] traceBytes = captureTrace(() -> {
            PerfettoTrace.instant(sCategory, "phase-1").emit();
            PerfettoTrace.instant(sCategory, "phase-2").emit();
        });

        RavenwoodPerfettoTraceVerifier.assertQueryEquals(
                traceBytes,
                "SELECT name FROM slice ORDER BY ts;",
                """
                "name"
                "phase-1"
                "phase-2"
                """);
    }

    @Test
    public void dumpTrace_writesBytesToDisk() throws Exception {
        final byte[] traceBytes = captureTrace(() -> {
            PerfettoTrace.instant(sCategory, "for-dump").emit();
        });
        final Path out = Files.createTempFile("ravenwood-verifier-dump-", ".perfetto-trace");
        try {
            final Path returned = RavenwoodPerfettoTraceVerifier.dumpTrace(traceBytes, out);
            assertThat(Files.exists(returned)).isTrue();
            assertThat(Files.readAllBytes(returned)).isEqualTo(traceBytes);
        } finally {
            Files.deleteIfExists(out);
        }
    }

    @Test
    public void assertQueryEquals_throwsOnMismatch() throws Exception {
        final byte[] traceBytes = captureTrace(() -> {
            PerfettoTrace.instant(sCategory, "actual").emit();
        });

        try {
            RavenwoodPerfettoTraceVerifier.assertQueryEquals(
                    traceBytes,
                    "SELECT name FROM slice;",
                    """
                    "name"
                    "expected"
                    """);
            throw new AssertionError("Expected mismatch to throw AssertionError");
        } catch (AssertionError expected) {
            assertThat(expected.getMessage()).contains("actual");
            assertThat(expected.getMessage()).contains("expected");
        }
    }

    private static byte[] captureTrace(Runnable emitter) throws Exception {
        final TraceConfig config = TraceConfig.newBuilder()
                .addBuffers(BufferConfig.newBuilder().setSizeKb(1024).build())
                .addDataSources(DataSource.newBuilder()
                        .setConfig(DataSourceConfig.newBuilder()
                                .setName("track_event")
                                .setTargetBuffer(0)
                                .setTrackEventConfig(TrackEventConfig.newBuilder()
                                        .addEnabledCategories(CATEGORY_NAME)
                                        .build())
                                .build())
                        .build())
                .build();
        final Session session = new Session(/* isBackendInProcess= */ true, config.toByteArray());
        emitter.run();
        return session.close();
    }
}
