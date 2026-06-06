/*
 * Copyright (C) 2019 The Android Open Source Project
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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.os.Build;
import android.platform.test.annotations.Presubmit;

import com.google.common.truth.Truth;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import perfetto.protos.ProtologCommon;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@Presubmit
@RunWith(JUnit4.class)
public class ProtoLogViewerConfigReaderTest {
    private static final String TEST_GROUP_NAME = "MY_TEST_GROUP";
    private static final String TEST_GROUP_TAG = "TEST";

    private static final String OTHER_TEST_GROUP_NAME = "MY_OTHER_TEST_GROUP";
    private static final String OTHER_TEST_GROUP_TAG = "OTHER_TEST";

    private static final byte[] TEST_VIEWER_CONFIG =
            perfetto.protos.Protolog.ProtoLogViewerConfig.newBuilder()
            .addGroups(
                    perfetto.protos.Protolog.ProtoLogViewerConfig.Group.newBuilder()
                            .setId(1)
                            .setName(TEST_GROUP_NAME)
                            .setTag(TEST_GROUP_TAG))
            .addGroups(
                    perfetto.protos.Protolog.ProtoLogViewerConfig.Group.newBuilder()
                            .setId(2)
                            .setName(OTHER_TEST_GROUP_NAME)
                            .setTag(OTHER_TEST_GROUP_TAG))
            .addMessages(
                    perfetto.protos.Protolog.ProtoLogViewerConfig.MessageData.newBuilder()
                            .setMessageId(1)
                            .setMessage("My Test Log Message 1 %b")
                            .setLevel(ProtologCommon.ProtoLogLevel.PROTOLOG_LEVEL_DEBUG)
                            .setGroupId(1))
            .addMessages(
                    perfetto.protos.Protolog.ProtoLogViewerConfig.MessageData.newBuilder()
                            .setMessageId(2)
                            .setMessage("My Test Log Message 2 %b")
                            .setLevel(ProtologCommon.ProtoLogLevel.PROTOLOG_LEVEL_VERBOSE)
                            .setGroupId(1))
            .addMessages(
                    perfetto.protos.Protolog.ProtoLogViewerConfig.MessageData.newBuilder()
                            .setMessageId(3)
                            .setMessage("My Test Log Message 3 %b")
                            .setLevel(ProtologCommon.ProtoLogLevel.PROTOLOG_LEVEL_WARN)
                            .setGroupId(1))
            .addMessages(
                    perfetto.protos.Protolog.ProtoLogViewerConfig.MessageData.newBuilder()
                            .setMessageId(4)
                            .setMessage("My Test Log Message 4 %b")
                            .setLevel(ProtologCommon.ProtoLogLevel.PROTOLOG_LEVEL_ERROR)
                            .setGroupId(2))
            .addMessages(
                    perfetto.protos.Protolog.ProtoLogViewerConfig.MessageData.newBuilder()
                            .setMessageId(5)
                            .setMessage("My Test Log Message 5 %b")
                            .setLevel(ProtologCommon.ProtoLogLevel.PROTOLOG_LEVEL_WTF)
                            .setGroupId(2))
            .build().toByteArray();

    private final ViewerConfigInputStreamProvider mViewerConfigInputStreamProvider =
            () -> new AutoClosableProtoInputStream(TEST_VIEWER_CONFIG);

    private ProtoLogViewerConfigReader mConfig;

    @Before
    public void before() {
        mConfig = new ProtoLogViewerConfigReader(mViewerConfigInputStreamProvider);
    }

    @Test
    public void getViewerString_notLoaded() {
        assertNull(mConfig.getViewerString(1));
    }

    @Test
    public void loadViewerConfig() {
        mConfig.loadViewerConfig(new String[] { TEST_GROUP_NAME });
        assertEquals("My Test Log Message 1 %b", mConfig.getViewerString(1));
        assertEquals("My Test Log Message 2 %b", mConfig.getViewerString(2));
        assertEquals("My Test Log Message 3 %b", mConfig.getViewerString(3));
        assertNull(mConfig.getViewerString(4));
        assertNull(mConfig.getViewerString(5));
    }

    @Test
    public void unloadViewerConfig() {
        mConfig.loadViewerConfig(new String[] { TEST_GROUP_NAME, OTHER_TEST_GROUP_NAME });
        mConfig.unloadViewerConfig(new String[] { TEST_GROUP_NAME });
        assertNull(mConfig.getViewerString(1));
        assertNull(mConfig.getViewerString(2));
        assertNull(mConfig.getViewerString(3));
        assertEquals("My Test Log Message 4 %b", mConfig.getViewerString(4));
        assertEquals("My Test Log Message 5 %b", mConfig.getViewerString(5));

        mConfig.unloadViewerConfig(new String[] { OTHER_TEST_GROUP_NAME });
        assertNull(mConfig.getViewerString(4));
        assertNull(mConfig.getViewerString(5));
    }

    @Test
    public void viewerConfigIsOnDevice() {
        Assume.assumeFalse(Build.FINGERPRINT.contains("robolectric"));

        final String[] viewerConfigPaths;
        viewerConfigPaths = new String[] {
                "/system_ext/etc/wmshell.protolog.pb",
                "/system/etc/core.protolog.pb",
        };

        for (final var viewerConfigPath : viewerConfigPaths) {
            File f = new File(viewerConfigPath);

            Truth.assertWithMessage(f.getAbsolutePath() + " exists").that(f.exists()).isTrue();
        }

    }

    @Test
    public void loadUnloadAndReloadViewerConfig() {
        loadViewerConfig();
        unloadViewerConfig();
        loadViewerConfig();
        unloadViewerConfig();
    }

    @Test
    public void testMessageHashIsAvailableInFile() throws IOException {
        Truth.assertThat(mConfig.messageHashIsAvailableInFile(1)).isTrue();
        Truth.assertThat(mConfig.messageHashIsAvailableInFile(2)).isTrue();
        Truth.assertThat(mConfig.messageHashIsAvailableInFile(3)).isTrue();
        Truth.assertThat(mConfig.messageHashIsAvailableInFile(4)).isTrue();
        Truth.assertThat(mConfig.messageHashIsAvailableInFile(5)).isTrue();
        Truth.assertThat(mConfig.messageHashIsAvailableInFile(6)).isFalse();
    }

    @Test
    public void testGetMessageDataForHashFromFile() throws IOException {
        ProtoLogViewerConfigReader.MessageData data1 = mConfig.getMessageDataForHashFromFile(1);
        Truth.assertThat(data1).isNotNull();
        Truth.assertThat(data1.message).isEqualTo("My Test Log Message 1 %b");
        Truth.assertThat(data1.group).isEqualTo(TEST_GROUP_NAME);

        ProtoLogViewerConfigReader.MessageData data4 = mConfig.getMessageDataForHashFromFile(4);
        Truth.assertThat(data4).isNotNull();
        Truth.assertThat(data4.message).isEqualTo("My Test Log Message 4 %b");
        Truth.assertThat(data4.group).isEqualTo(OTHER_TEST_GROUP_NAME);

        Truth.assertThat(mConfig.getMessageDataForHashFromFile(6)).isNull();
    }

    private static final int CONCURRENCY_TEST_GROUPS = 10;
    private static final int CONCURRENCY_TEST_MESSAGES_PER_GROUP = 10;

    private static byte[] buildConcurrencyTestViewerConfig() {
        perfetto.protos.Protolog.ProtoLogViewerConfig.Builder builder =
                perfetto.protos.Protolog.ProtoLogViewerConfig.newBuilder();
        for (int g = 0; g < CONCURRENCY_TEST_GROUPS; g++) {
            builder.addGroups(
                    perfetto.protos.Protolog.ProtoLogViewerConfig.Group.newBuilder()
                            .setId(g)
                            .setName("GROUP_" + g)
                            .setTag("TAG_" + g));
            for (int m = 0; m < CONCURRENCY_TEST_MESSAGES_PER_GROUP; m++) {
                long hash = g * 1000L + m;
                builder.addMessages(
                        perfetto.protos.Protolog.ProtoLogViewerConfig.MessageData.newBuilder()
                                .setMessageId(hash)
                                .setMessage("Message " + hash)
                                .setGroupId(g));
            }
        }
        return builder.build().toByteArray();
    }

    @Test
    public void testConcurrentReadAndWrite() throws Exception {
        byte[] testViewerConfig = buildConcurrencyTestViewerConfig();
        ViewerConfigInputStreamProvider provider =
                () -> new AutoClosableProtoInputStream(testViewerConfig);
        ProtoLogViewerConfigReader configReader = new ProtoLogViewerConfigReader(provider);

        final int numReaderThreads = 4;
        final int numWriterIterations = 20;
        final AtomicBoolean writerRunning = new AtomicBoolean(true);
        final AtomicReference<Throwable> exception = new AtomicReference<>();

        Thread[] readers = new Thread[numReaderThreads];
        for (int i = 0; i < numReaderThreads; i++) {
            readers[i] = new Thread(() -> {
                java.util.Random random = new java.util.Random();
                while (writerRunning.get()) {
                    for (int j = 0; j < 100; j++) {
                        long hash = random.nextInt(CONCURRENCY_TEST_GROUPS) * 1000L
                                + random.nextInt(CONCURRENCY_TEST_MESSAGES_PER_GROUP);
                        configReader.getViewerString(hash);
                    }
                    // Yield to avoid starving the writer thread
                    Thread.yield();
                }
            });
        }

        Thread writer = new Thread(() -> {
            try {
                for (int iter = 0; iter < numWriterIterations; iter++) {
                    for (int i = 0; i < CONCURRENCY_TEST_GROUPS; i++) {
                        configReader.loadViewerConfig(new String[] { "GROUP_" + i });
                    }
                    for (int i = 0; i < CONCURRENCY_TEST_GROUPS; i++) {
                        configReader.unloadViewerConfig(new String[] { "GROUP_" + i });
                    }
                }
            } catch (Exception e) {
                exception.set(e);
            } finally {
                writerRunning.set(false);
            }
        });

        writer.setUncaughtExceptionHandler((t, e) -> exception.set(e));
        for (Thread r : readers) {
            r.setUncaughtExceptionHandler((t, e) -> exception.set(e));
        }

        for (Thread r : readers) {
            r.start();
        }
        writer.start();

        writer.join();
        for (Thread r : readers) {
            r.join();
        }

        if (exception.get() != null) {
            throw new AssertionError("Concurrent execution failed", exception.get());
        }
    }
}
