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

import static org.junit.Assert.assertThrows;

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

@RunWith(JUnit4.class)
public final class TraceProcessorTest {

    static {
        System.loadLibrary("perfetto_framework_jni");
        PerfettoTrace.registerWithDebugChecks(true);
    }

    private static final String CATEGORY_NAME = "trace-processor-test";
    private static final Category sCategory = new Category(CATEGORY_NAME);

    static {
        sCategory.register();
    }

    @Test
    public void executeQuery_iteratesAllRows() throws Exception {
        final byte[] traceBytes = captureTrace(() -> {
            PerfettoTrace.instant(sCategory, "alpha").emit();
            PerfettoTrace.instant(sCategory, "beta").emit();
            PerfettoTrace.instant(sCategory, "gamma").emit();
        });

        try (TraceProcessor tp = new TraceProcessor()) {
            tp.parse(traceBytes);
            try (QueryResult r = tp.executeQuery("SELECT name FROM slice ORDER BY ts;")) {
                assertThat(r.columnCount()).isEqualTo(1);
                assertThat(r.columnName(0)).isEqualTo("name");
                assertThat(r.columnIndex("name")).isEqualTo(0);

                assertThat(r.next()).isTrue();
                assertThat(r.getString("name")).isEqualTo("alpha");
                assertThat(r.next()).isTrue();
                assertThat(r.getString(0)).isEqualTo("beta");
                assertThat(r.next()).isTrue();
                assertThat(r.getString("name")).isEqualTo("gamma");
                assertThat(r.next()).isFalse();
            }
        }
    }

    @Test
    public void executeQuery_typedAccessors() throws Exception {
        final byte[] traceBytes = captureTrace(() -> {
            PerfettoTrace.instant(sCategory, "first").emit();
        });

        try (TraceProcessor tp = new TraceProcessor()) {
            tp.parse(traceBytes);
            try (QueryResult r = tp.executeQuery(
                    "SELECT name, ts, 3.14 AS pi FROM slice LIMIT 1;")) {
                assertThat(r.next()).isTrue();
                assertThat(r.getString("name")).isEqualTo("first");
                assertThat(r.getLong("ts")).isGreaterThan(0L);
                assertThat(r.getDouble("pi")).isEqualTo(3.14);
            }
        }
    }

    @Test
    public void parse_chunked() throws Exception {
        final byte[] traceBytes = captureTrace(() -> {
            PerfettoTrace.instant(sCategory, "chunked").emit();
        });
        final int half = traceBytes.length / 2;
        final byte[] firstHalf = new byte[half];
        final byte[] secondHalf = new byte[traceBytes.length - half];
        System.arraycopy(traceBytes, 0, firstHalf, 0, half);
        System.arraycopy(traceBytes, half, secondHalf, 0, secondHalf.length);

        try (TraceProcessor tp = new TraceProcessor()) {
            tp.parse(firstHalf);
            tp.parse(secondHalf);
            try (QueryResult r = tp.executeQuery("SELECT name FROM slice;")) {
                assertThat(r.next()).isTrue();
                assertThat(r.getString("name")).isEqualTo("chunked");
            }
        }
    }

    @Test
    public void close_idempotentAndPropagatesToChildren() throws Exception {
        final byte[] traceBytes = captureTrace(() -> {
            PerfettoTrace.instant(sCategory, "lifecycle").emit();
        });

        final TraceProcessor tp = new TraceProcessor();
        tp.parse(traceBytes);
        final QueryResult r = tp.executeQuery("SELECT name FROM slice;");
        assertThat(r.next()).isTrue();
        assertThat(r.getString(0)).isEqualTo("lifecycle");

        tp.close();
        // Closing the parent should have closed the child too.
        assertThrows(IllegalStateException.class, () -> r.next());
        // close() is idempotent.
        tp.close();
        r.close();
    }

    @Test
    public void parse_afterExecuteQueryThrows() throws Exception {
        final byte[] traceBytes = captureTrace(() -> {
            PerfettoTrace.instant(sCategory, "finalized").emit();
        });
        try (TraceProcessor tp = new TraceProcessor()) {
            tp.parse(traceBytes);
            try (QueryResult r = tp.executeQuery("SELECT 1;")) {
                while (r.next()) {
                    // exhaust
                }
            }
            assertThrows(IllegalStateException.class, () -> tp.parse(traceBytes));
        }
    }

    @Test
    public void columnIndex_unknownColumnReturnsNegative() throws Exception {
        final byte[] traceBytes = captureTrace(() -> {
            PerfettoTrace.instant(sCategory, "x").emit();
        });
        try (TraceProcessor tp = new TraceProcessor()) {
            tp.parse(traceBytes);
            try (QueryResult r = tp.executeQuery("SELECT name FROM slice LIMIT 1;")) {
                assertThat(r.columnIndex("not_a_column")).isEqualTo(-1);
                assertThrows(IllegalArgumentException.class, () -> r.get("not_a_column"));
            }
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
