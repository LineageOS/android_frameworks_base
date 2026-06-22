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

package android.view;

import static com.google.common.truth.Truth.assertThat;

import android.os.PerfettoCategories;
import android.platform.test.annotations.DisabledOnRavenwood;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.dev.perfetto.sdk.PerfettoTrace;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import perfetto.protos.DataSourceConfigOuterClass.DataSourceConfig;
import perfetto.protos.TraceConfigOuterClass.TraceConfig;
import perfetto.protos.TraceConfigOuterClass.TraceConfig.BufferConfig;
import perfetto.protos.TraceConfigOuterClass.TraceConfig.DataSource;
import perfetto.protos.TraceOuterClass.Trace;
import perfetto.protos.TracePacketOuterClass.TracePacket;
import perfetto.protos.TrackEventConfigOuterClass.TrackEventConfig;
import perfetto.protos.TrackEventOuterClass.TrackEvent;

/**
 * Tests for {@link ViewInvalidationTracer}.
 */
@RunWith(AndroidJUnit4.class)
@DisabledOnRavenwood(blockedBy = PerfettoTrace.class)
public class ViewInvalidationTracerTest {

    private boolean mOriginalEnabled;

    @Before
    public void setUp() {
        PerfettoTrace.register(true);
        PerfettoCategories.registerCategories();
        mOriginalEnabled = ViewInvalidationTracer.sEnabled;
        ViewInvalidationTracer.sEnabled = true;
    }

    @After
    public void tearDown() {
        ViewInvalidationTracer.sEnabled = mOriginalEnabled;
    }

    @Test
    public void testRecordAndTrace() throws Exception {
        TraceConfig traceConfig = getTraceConfig("view_invalidation");
        PerfettoTrace.Session session = new PerfettoTrace.Session(true, traceConfig.toByteArray());

        ViewInvalidationTracer tracer = new ViewInvalidationTracer();
        tracer.recordInvalidation(null);
        tracer.traceTraversals("TestWindow");

        byte[] traceBytes = session.close();
        Trace trace = Trace.parseFrom(traceBytes);

        boolean hasRecordEvent = false;
        boolean hasTraversalEvent = false;
        long flowId = -1;

        for (TracePacket packet : trace.getPacketList()) {
            if (packet.hasTrackEvent()) {
                TrackEvent event = packet.getTrackEvent();
                if (TrackEvent.Type.TYPE_INSTANT.equals(event.getType())) {
                    // recordInvalidation emits two instant events.
                    // One from expensiveDebugCallStack (with flow) and one from
                    // PerfettoTrace.instant.
                    if (event.getFlowIdsCount() > 0) {
                        hasRecordEvent = true;
                        flowId = event.getFlowIds(0);
                    }

                    // traceTraversals emits one instant event with terminating flow.
                    if (event.getTerminatingFlowIdsCount() > 0) {
                        hasTraversalEvent = true;
                        assertThat(event.getTerminatingFlowIds(0)).isEqualTo(flowId);
                    }
                }
            }
        }

        assertThat(hasRecordEvent).isTrue();
        assertThat(hasTraversalEvent).isTrue();
        assertThat(flowId).isNotEqualTo(-1);
    }

    @Test
    public void testDisabled() throws Exception {
        // No session active, so category should be disabled by default or at least not emitting.
        ViewInvalidationTracer tracer = new ViewInvalidationTracer();

        // This should not crash and not do anything since category is disabled.
        tracer.recordInvalidation(null);
        tracer.traceTraversals("TestWindow");
    }

    private TraceConfig getTraceConfig(String cat) {
        BufferConfig bufferConfig = BufferConfig.newBuilder().setSizeKb(1024).build();
        TrackEventConfig trackEventConfig = TrackEventConfig
                .newBuilder()
                .addEnabledCategories(cat)
                .build();
        DataSourceConfig dsConfig = DataSourceConfig
                .newBuilder()
                .setName("track_event")
                .setTargetBuffer(0)
                .setTrackEventConfig(trackEventConfig)
                .build();
        DataSource ds = DataSource.newBuilder().setConfig(dsConfig).build();
        return TraceConfig
                .newBuilder()
                .addBuffers(bufferConfig)
                .addDataSources(ds)
                .build();
    }
}
