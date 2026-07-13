/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.internal.protolog;

import static android.tools.traces.Utils.busyWaitForDataSourceRegistration;
import static android.tracing.perfetto.TestUtils.createTempWriter;

import static perfetto.protos.TracePacketOuterClass.TracePacket.SequenceFlags.SEQ_NEEDS_INCREMENTAL_STATE;

import android.tools.Tag;
import android.tools.io.TraceType;
import android.tools.traces.io.ResultReader;
import android.tools.traces.monitors.PerfettoTraceMonitor;
import android.tracing.perfetto.DataSourceParams;
import android.tracing.perfetto.InitArguments;
import android.tracing.perfetto.Producer;

import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.protolog.common.IProtoLogGroup;
import com.android.internal.protolog.common.LogLevel;
import com.android.internal.tracing.winscope.protos.lite.FrameworksNativeWinscope;
import com.android.internal.tracing.winscope.protos.lite.FrameworksNativeWinscope.FrameworksNativeWinscopeTracePacket;

import com.google.common.truth.Truth;
import com.google.protobuf.ExtensionRegistryLite;

import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import perfetto.protos.TraceOuterClass.Trace;

import java.io.File;
import java.io.IOException;
import java.util.List;

@RunWith(JUnit4.class)
public class UnprocessedPerfettoProtoLogImplTest {
    @Rule
    public final ProtoLogTestRule mProtoLogTestRule = new ProtoLogTestRule();

    private static final String TEST_PROTOLOG_DATASOURCE_NAME = getTestDsName();

    private final File mTracingDirectory = InstrumentationRegistry.getInstrumentation()
            .getTargetContext().getFilesDir();

    private static ProtoLogDataSource sTestDataSource;
    private static UnprocessedPerfettoProtoLogImpl sProtoLog;

    public UnprocessedPerfettoProtoLogImplTest() throws IOException { }

    private static String getTestDsName() {
        return "test.android.protolog";
    }

    @BeforeClass
    public static void setUp() throws Exception {
        if (android.tracing.Flags.javaNativeProtolog()) {
            ProtoLogNative.init(ProtoLogNative.PERFETTO_BACKEND_IN_PROCESS
                    | ProtoLogNative.PERFETTO_BACKEND_SYSTEM);
        }
        sTestDataSource = new ProtoLogDataSource(TEST_PROTOLOG_DATASOURCE_NAME);
        DataSourceParams params =
                new DataSourceParams.Builder()
                        .setBufferExhaustedPolicy(
                                DataSourceParams
                                        .PERFETTO_DS_BUFFER_EXHAUSTED_POLICY_DROP)
                        .build();
        Producer.init(InitArguments.DEFAULTS);
        sTestDataSource.register(params);

        sProtoLog = new UnprocessedPerfettoProtoLogImpl(sTestDataSource,
                TestProtoLogGroup.values());
        sProtoLog.enable();

        busyWaitForDataSourceRegistration(TEST_PROTOLOG_DATASOURCE_NAME);
    }

    @Before
    public void before() {
        TestProtoLogGroup.TEST_GROUP.setLogToLogcat(false);
    }

    @After
    public void tearDown() {
        ProtoLogImpl.setSingleInstance(null);
    }

    @AfterClass
    public static void tearDownClass() {
        if (sProtoLog != null) {
            sProtoLog.disable();
        }
    }

    @Test
    public void incrementalStateFlagSetForUnprocessedMessage() throws IOException {
        PerfettoTraceMonitor traceMonitor = PerfettoTraceMonitor.newBuilder()
                .enableProtoLog(true, List.of(), TEST_PROTOLOG_DATASOURCE_NAME)
                .build();

        final var writer = createTempWriter(mTracingDirectory);
        try {
            traceMonitor.start();

            // Log a message with a string format. The message format string is the only
            // interned data.
            sProtoLog.log(LogLevel.DEBUG, TestProtoLogGroup.TEST_GROUP,
                    "My Unprocessed Message");
        } finally {
            traceMonitor.stop(writer);
        }

        final ResultReader reader = new ResultReader(writer.write());
        final var traceBytes = reader.readBytes(TraceType.PERFETTO, Tag.ALL);
        final ExtensionRegistryLite registry = ExtensionRegistryLite.newInstance();
        FrameworksNativeWinscope.registerAllExtensions(registry);
        final var trace = Trace.parseFrom(traceBytes, registry);

        final var targetViewerConfigs = trace.getPacketList().stream()
                .filter(p -> p.hasExtension(
                        FrameworksNativeWinscopeTracePacket.protologViewerConfig))
                .map(p -> p.getExtension(FrameworksNativeWinscopeTracePacket.protologViewerConfig))
                .filter(config ->
                        config.getMessagesList().stream()
                                .anyMatch(messageConfig ->
                                        messageConfig.getMessage()
                                                .equals("My Unprocessed Message")
                                ) && config.getMessagesCount() == 1
                )
                .toList();

        Truth.assertThat(targetViewerConfigs).hasSize(1);
        final var targetViewerConfig = targetViewerConfigs.getFirst();
        Truth.assertThat(targetViewerConfig.getMessagesList()).hasSize(1);
        final var targetMessageId = targetViewerConfig.getMessages(0).getMessageId();

        final var targetProtoLogMessagePackets = trace.getPacketList().stream()
                .filter(p -> p.hasExtension(FrameworksNativeWinscopeTracePacket.protologMessage))
                .filter(packet -> packet.getExtension(
                                FrameworksNativeWinscopeTracePacket.protologMessage)
                        .getMessageId() == targetMessageId)
                .toList();

        Truth.assertThat(targetProtoLogMessagePackets).hasSize(1);
        final var targetProtoLogMessagePacket = targetProtoLogMessagePackets.getFirst();
        Truth.assertWithMessage("SEQ_NEEDS_INCREMENTAL_STATE flag should be set")
                .that(targetProtoLogMessagePacket.getSequenceFlags()
                        & SEQ_NEEDS_INCREMENTAL_STATE.getNumber())
                .isEqualTo(SEQ_NEEDS_INCREMENTAL_STATE.getNumber());
    }

    private enum TestProtoLogGroup implements IProtoLogGroup {
        TEST_GROUP(true, false, "TEST_TAG");

        private final boolean mEnabled;
        private volatile boolean mLogToLogcat;
        private final String mTag;

        TestProtoLogGroup(boolean enabled, boolean logToLogcat, String tag) {
            this.mEnabled = enabled;
            this.mLogToLogcat = logToLogcat;
            this.mTag = tag;
        }

        @Override
        public boolean isEnabled() {
            return mEnabled;
        }

        @Override
        public boolean isLogToLogcat() {
            return mLogToLogcat;
        }

        @Override
        public String getTag() {
            return mTag;
        }

        @Override
        public void setLogToLogcat(boolean logToLogcat) {
            this.mLogToLogcat = logToLogcat;
        }

        @Override
        public int getId() {
            return ordinal();
        }
    }
}
