/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;

import static java.io.File.createTempFile;
import static java.nio.file.Files.createTempDirectory;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.DeadObjectException;
import android.os.IBinder;
import android.os.RemoteException;
import android.platform.test.annotations.Presubmit;
import android.tools.Tag;
import android.tools.io.TraceType;
import android.tools.traces.io.ResultReader;
import android.tools.traces.io.ResultWriter;
import android.tools.traces.monitors.PerfettoTraceMonitor;

import com.android.internal.protolog.IProtoLogConfigurationService.RegisterClientArgs;
import com.android.internal.tracing.winscope.protos.lite.FrameworksNativeWinscope;
import com.android.internal.tracing.winscope.protos.lite.FrameworksNativeWinscope.FrameworksNativeWinscopeTracePacket;
import com.android.internal.tracing.winscope.protos.lite.Protolog.ProtoLogLevel;
import com.android.internal.tracing.winscope.protos.lite.Protolog.ProtoLogViewerConfig;

import com.google.common.truth.Truth;
import com.google.protobuf.ExtensionRegistryLite;
import com.google.protobuf.InvalidProtocolBufferException;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnitRunner;

import perfetto.protos.TraceOuterClass.Trace;
import perfetto.protos.TracePacketOuterClass.TracePacket;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;

/**
 * Test class for {@link ProtoLogImpl}.
 */
@Presubmit
@RunWith(MockitoJUnitRunner.class)
public class ProtoLogConfigurationServiceTest {

    private static final String TEST_GROUP = "MY_TEST_GROUP";
    private static final String OTHER_TEST_GROUP = "MY_OTHER_TEST_GROUP";

    private static final ProtoLogViewerConfig VIEWER_CONFIG =
            ProtoLogViewerConfig.newBuilder()
                    .addGroups(
                            ProtoLogViewerConfig.Group.newBuilder()
                                    .setId(1)
                                    .setName(TEST_GROUP)
                                    .setTag(TEST_GROUP)
                    ).addMessages(
                            ProtoLogViewerConfig.MessageData.newBuilder()
                                    .setMessageId(1)
                                    .setMessage("My Test Debug Log Message %b")
                                    .setLevel(ProtoLogLevel.PROTOLOG_LEVEL_DEBUG)
                                    .setGroupId(1)
                    ).addMessages(
                            ProtoLogViewerConfig.MessageData.newBuilder()
                                    .setMessageId(2)
                                    .setMessage("My Test Verbose Log Message %b")
                                    .setLevel(ProtoLogLevel.PROTOLOG_LEVEL_VERBOSE)
                                    .setGroupId(1)
                    ).build();

    @Mock
    Context mMockContext;

    @Mock
    IProtoLogClient mMockClient;

    @Mock
    IProtoLogClient mSecondMockClient;

    @Mock
    IBinder mMockClientBinder;

    @Mock
    IBinder mSecondMockClientBinder;

    private final File mTracingDirectory = createTempDirectory("temp").toFile();

    private final ResultWriter mWriter = new ResultWriter()
            .withName(createTempFile("temp", "").getName())
            .withOutputDir(mTracingDirectory)
            .setRunComplete();

    @Captor
    ArgumentCaptor<IBinder.DeathRecipient> mDeathRecipientArgumentCaptor;

    @Captor
    ArgumentCaptor<IBinder.DeathRecipient> mSecondDeathRecipientArgumentCaptor;

    private File mViewerConfigFile;
    private List<String> mTrustedPaths;

    public ProtoLogConfigurationServiceTest() throws IOException {
    }

    @Before
    public void setUp() {
        Mockito.when(mMockClient.asBinder()).thenReturn(mMockClientBinder);
        Mockito.when(mSecondMockClient.asBinder()).thenReturn(mSecondMockClientBinder);

        try {
            mViewerConfigFile = File.createTempFile("viewer-config", ".protolog.pb");
            try (var fos = new FileOutputStream(mViewerConfigFile);
                    BufferedOutputStream bos = new BufferedOutputStream(fos)) {

                bos.write(VIEWER_CONFIG.toByteArray());
            }
            mTrustedPaths = List.of(mViewerConfigFile.getCanonicalFile().getParent() + "/");
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void canRegisterClientWithGroupsOnly() throws RemoteException {
        final ProtoLogConfigurationService service =
                new ProtoLogConfigurationServiceImpl(mMockContext);

        final RegisterClientArgs args = new RegisterClientArgs();
        args.groups = new String[] { TEST_GROUP };
        args.groupsDefaultLogcatStatus = new boolean[] { true };
        service.registerClient(mMockClient, args);

        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isTrue();
        Truth.assertThat(service.getGroups()).asList().containsExactly(TEST_GROUP);
    }

    @Test
    public void willDumpViewerConfigOnlyOnceOnTraceStop()
            throws RemoteException, InvalidProtocolBufferException {
        final ProtoLogConfigurationService service = new ProtoLogConfigurationServiceImpl(
                mMockContext,
                ProtoLog.getSharedSingleInstanceDataSource(),
                mTrustedPaths);

        final RegisterClientArgs args = new RegisterClientArgs();
        args.groups = new String[] { TEST_GROUP };
        args.groupsDefaultLogcatStatus = new boolean[] { true };
        args.viewerConfigFile = mViewerConfigFile.getAbsolutePath();

        service.registerClient(mMockClient, args);
        service.registerClient(mSecondMockClient, args);

        PerfettoTraceMonitor traceMonitor =
                PerfettoTraceMonitor.newBuilder().enableProtoLog().build();

        traceMonitor.start();
        traceMonitor.stop(mWriter);
        final ResultReader reader = new ResultReader(mWriter.write());
        final byte[] traceData = reader.readBytes(TraceType.PERFETTO, Tag.ALL);

        final ExtensionRegistryLite registry = ExtensionRegistryLite.newInstance();
        FrameworksNativeWinscope.registerAllExtensions(registry);
        final Trace trace = Trace.parseFrom(traceData, registry);

        final List<TracePacket> configPackets = trace.getPacketList().stream()
                .filter(it -> it.hasExtension(
                        FrameworksNativeWinscopeTracePacket.protologViewerConfig))
                // Exclude viewer configs from regular system tracing
                .filter(it ->
                        it.getExtension(FrameworksNativeWinscopeTracePacket.protologViewerConfig)
                                .getGroups(0).getName().equals(TEST_GROUP))
                .toList();
        Truth.assertThat(configPackets).hasSize(1);
        Truth.assertThat(configPackets.get(0).getExtension(
                FrameworksNativeWinscopeTracePacket.protologViewerConfig).toString())
                .isEqualTo(VIEWER_CONFIG.toString());
    }

    @Test
    public void willDumpViewerConfigOnLastClientDisconnected()
            throws RemoteException, FileNotFoundException {
        final ProtoLogConfigurationServiceImpl.ViewerConfigFileTracer tracer =
                Mockito.mock(ProtoLogConfigurationServiceImpl.ViewerConfigFileTracer.class);
        final ProtoLogConfigurationService service = new ProtoLogConfigurationServiceImpl(
                mMockContext,
                ProtoLog.getSharedSingleInstanceDataSource(),
                tracer,
                mTrustedPaths);

        final RegisterClientArgs args = new RegisterClientArgs();
        args.groups = new String[] { TEST_GROUP };
        args.groupsDefaultLogcatStatus = new boolean[] { true };
        args.viewerConfigFile = mViewerConfigFile.getAbsolutePath();

        service.registerClient(mMockClient, args);
        service.registerClient(mSecondMockClient, args);

        Mockito.verify(mMockClientBinder)
                .linkToDeath(mDeathRecipientArgumentCaptor.capture(), anyInt());
        Mockito.verify(mSecondMockClientBinder)
                .linkToDeath(mSecondDeathRecipientArgumentCaptor.capture(), anyInt());

        mDeathRecipientArgumentCaptor.getValue().binderDied(mMockClientBinder);
        Mockito.verify(tracer, never()).trace(any(), any());
        mSecondDeathRecipientArgumentCaptor.getValue().binderDied(mSecondMockClientBinder);
        Mockito.verify(tracer).trace(any(), eq(mViewerConfigFile.getAbsolutePath()));
    }

    @Test
    public void sendEnableLoggingToLogcatToClient() throws RemoteException {
        final var service = new ProtoLogConfigurationServiceImpl(mMockContext);

        final RegisterClientArgs args = new RegisterClientArgs();
        args.groups = new String[] { TEST_GROUP };
        args.groupsDefaultLogcatStatus = new boolean[] { false };
        service.registerClient(mMockClient, args);

        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isFalse();
        service.enableProtoLogToLogcat(Mockito.mock(PrintWriter.class), TEST_GROUP);
        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isTrue();

        Mockito.verify(mMockClient).toggleLogcat(eq(true),
                Mockito.argThat(it -> it.length == 1 && it[0].equals(TEST_GROUP)));
    }

    @Test
    public void sendDisableLoggingToLogcatToClient() throws RemoteException {
        final ProtoLogConfigurationService service =
                new ProtoLogConfigurationServiceImpl(mMockContext);

        final RegisterClientArgs args = new RegisterClientArgs();
        args.groups = new String[] { TEST_GROUP };
        args.groupsDefaultLogcatStatus = new boolean[] { true };
        service.registerClient(mMockClient, args);

        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isTrue();
        service.disableProtoLogToLogcat(Mockito.mock(PrintWriter.class), TEST_GROUP);
        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isFalse();

        Mockito.verify(mMockClient).toggleLogcat(eq(false),
                Mockito.argThat(it -> it.length == 1 && it[0].equals(TEST_GROUP)));
    }

    @Test
    public void doNotSendLoggingToLogcatToClientWithoutRegisteredGroup() throws RemoteException {
        final ProtoLogConfigurationService service =
                new ProtoLogConfigurationServiceImpl(mMockContext);

        final RegisterClientArgs args = new RegisterClientArgs();
        args.groups = new String[] { TEST_GROUP };
        args.groupsDefaultLogcatStatus = new boolean[] { false };

        service.registerClient(mMockClient, args);

        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isFalse();
        service.enableProtoLogToLogcat(Mockito.mock(PrintWriter.class), OTHER_TEST_GROUP);
        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isFalse();

        Mockito.verify(mMockClient, never()).toggleLogcat(anyBoolean(), any());
    }

    @Test
    public void sendEnableLoggingToLogcatToAllClientsWhenNoGroupIsProvided()
            throws RemoteException {
        final var service = new ProtoLogConfigurationServiceImpl(mMockContext);

        final RegisterClientArgs args = new RegisterClientArgs();
        args.groups = new String[] { TEST_GROUP };
        args.groupsDefaultLogcatStatus = new boolean[] { false };
        service.registerClient(mMockClient, args);

        final RegisterClientArgs secondClientArgs = new RegisterClientArgs();
        secondClientArgs.groups = new String[] { OTHER_TEST_GROUP };
        secondClientArgs.groupsDefaultLogcatStatus = new boolean[] { false };
        service.registerClient(mSecondMockClient, secondClientArgs);

        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isFalse();
        Truth.assertThat(service.isLoggingToLogcat(OTHER_TEST_GROUP)).isFalse();

        service.enableProtoLogToLogcat(Mockito.mock(PrintWriter.class));

        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isTrue();
        Truth.assertThat(service.isLoggingToLogcat(OTHER_TEST_GROUP)).isTrue();

        Mockito.verify(mMockClient).toggleLogcat(eq(true),
                Mockito.argThat(it -> it.length == 1 && it[0].equals(TEST_GROUP)));
        Mockito.verify(mSecondMockClient).toggleLogcat(eq(true),
                Mockito.argThat(it -> it.length == 1 && it[0].equals(OTHER_TEST_GROUP)));
    }

    @Test
    public void sendDisableLoggingToLogcatToAllClientsWhenNoGroupIsProvided()
            throws RemoteException {
        final ProtoLogConfigurationService service =
                new ProtoLogConfigurationServiceImpl(mMockContext);

        final RegisterClientArgs args = new RegisterClientArgs();
        args.groups = new String[] { TEST_GROUP };
        args.groupsDefaultLogcatStatus = new boolean[] { true };
        service.registerClient(mMockClient, args);

        final RegisterClientArgs secondClientArgs = new RegisterClientArgs();
        secondClientArgs.groups = new String[] { OTHER_TEST_GROUP };
        secondClientArgs.groupsDefaultLogcatStatus = new boolean[] { true };
        service.registerClient(mSecondMockClient, secondClientArgs);

        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isTrue();
        Truth.assertThat(service.isLoggingToLogcat(OTHER_TEST_GROUP)).isTrue();

        service.disableProtoLogToLogcat(Mockito.mock(PrintWriter.class));

        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isFalse();
        Truth.assertThat(service.isLoggingToLogcat(OTHER_TEST_GROUP)).isFalse();

        Mockito.verify(mMockClient).toggleLogcat(eq(false),
                Mockito.argThat(it -> it.length == 1 && it[0].equals(TEST_GROUP)));
        Mockito.verify(mSecondMockClient).toggleLogcat(eq(false),
                Mockito.argThat(it -> it.length == 1 && it[0].equals(OTHER_TEST_GROUP)));
    }

    @Test
    public void handlesToggleToLogcatBeforeClientIsRegistered() throws RemoteException {
        final ProtoLogConfigurationService service =
                new ProtoLogConfigurationServiceImpl(mMockContext);

        Truth.assertThat(service.getGroups()).asList().doesNotContain(TEST_GROUP);
        service.enableProtoLogToLogcat(Mockito.mock(PrintWriter.class), TEST_GROUP);
        Truth.assertThat(service.isLoggingToLogcat(TEST_GROUP)).isTrue();

        final RegisterClientArgs args = new RegisterClientArgs();
        args.groups = new String[] { TEST_GROUP };
        args.groupsDefaultLogcatStatus = new boolean[] { false };

        service.registerClient(mMockClient, args);

        Mockito.verify(mMockClient).toggleLogcat(eq(true),
                Mockito.argThat(it -> it.length == 1 && it[0].equals(TEST_GROUP)));
    }

    @Test
    public void doesNotThrowWhenClientDiesDuringToggle() throws RemoteException {
        // Verifies that a DeadObjectException is caught and handled gracefully.
        final var service = new ProtoLogConfigurationServiceImpl(mMockContext);
        final var mockPrintWriter = Mockito.mock(PrintWriter.class);

        // Register a client.
        final RegisterClientArgs args = new RegisterClientArgs();
        args.groups = new String[] { TEST_GROUP };
        args.groupsDefaultLogcatStatus = new boolean[] { false };
        service.registerClient(mMockClient, args);

        // Configure the mock client to throw DeadObjectException when toggleLogcat is called,
        // simulating a client process that has died.
        Mockito.doThrow(new DeadObjectException("Client died"))
                .when(mMockClient).toggleLogcat(anyBoolean(), any());

        // Call the method under test. This should not throw an exception.
        service.enableProtoLogToLogcat(mockPrintWriter, TEST_GROUP);

        // Verify that the service attempted to call the client.
        Mockito.verify(mMockClient).toggleLogcat(eq(true),
                Mockito.argThat(it -> it.length == 1 && it[0].equals(TEST_GROUP)));

        // Verify that the failure was reported to the PrintWriter.
        Mockito.verify(mockPrintWriter).println("- Failed (client may have died)");
    }

    @Test
    public void dumpsStatusCorrectly() throws RemoteException {
        final ProtoLogConfigurationService service =
                new ProtoLogConfigurationServiceImpl(
                        mMockContext,
                        ProtoLog.getSharedSingleInstanceDataSource(),
                        mTrustedPaths);
        final var stringWriter = new java.io.StringWriter();
        final var printWriter = new PrintWriter(stringWriter);

        final RegisterClientArgs args = new RegisterClientArgs();
        args.groups = new String[] { TEST_GROUP };
        args.groupsDefaultLogcatStatus = new boolean[] { true };
        args.viewerConfigFile = mViewerConfigFile.getAbsolutePath();
        service.registerClient(mMockClient, args);

        service.dump(printWriter);
        printWriter.flush();

        final String output = stringWriter.toString();
        Truth.assertThat(output).contains("ProtoLog Configuration Service");
        Truth.assertThat(output).contains("Registered clients: 1");
        Truth.assertThat(output).contains("Registered groups: 1");
        Truth.assertThat(output).contains("Viewer Config Files:");
        Truth.assertThat(output).contains(mViewerConfigFile.getAbsolutePath());
        Truth.assertThat(output).contains("Registered Groups:");
        Truth.assertThat(output).contains(TEST_GROUP + ": logcat=true");
        Truth.assertThat(output).contains("Clients:");
        Truth.assertThat(output).contains("Viewer config: " + mViewerConfigFile.getAbsolutePath());
        Truth.assertThat(output).contains("Groups: [" + TEST_GROUP + "]");
    }

    @Test
    public void dumpDeniedWithoutDumpPermission() {
        Mockito.when(mMockContext.checkCallingOrSelfPermission(android.Manifest.permission.DUMP))
                .thenReturn(PackageManager.PERMISSION_DENIED);

        final ProtoLogConfigurationServiceImpl service =
                new ProtoLogConfigurationServiceImpl(
                        mMockContext,
                        ProtoLog.getSharedSingleInstanceDataSource(),
                        mTrustedPaths);
        final var stringWriter = new java.io.StringWriter();
        final var printWriter = new PrintWriter(stringWriter);

        service.dump(new java.io.FileDescriptor(), printWriter, new String[0]);
        printWriter.flush();

        final String output = stringWriter.toString();
        Truth.assertThat(output)
                .contains("Permission Denial: can't dump ProtoLogConfigurationService");
        Truth.assertThat(output).doesNotContain("Active tracing instances:");
    }

    @Test
    public void dumpAllowedWithDumpPermission() {
        Mockito.when(mMockContext.checkCallingOrSelfPermission(android.Manifest.permission.DUMP))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        final ProtoLogConfigurationServiceImpl service =
                new ProtoLogConfigurationServiceImpl(
                        mMockContext,
                        ProtoLog.getSharedSingleInstanceDataSource(),
                        mTrustedPaths);
        final var stringWriter = new java.io.StringWriter();
        final var printWriter = new PrintWriter(stringWriter);

        service.dump(new java.io.FileDescriptor(), printWriter, new String[0]);
        printWriter.flush();

        final String output = stringWriter.toString();
        Truth.assertThat(output).contains("ProtoLog Configuration Service");
        Truth.assertThat(output).contains("Active tracing instances:");
    }
}
