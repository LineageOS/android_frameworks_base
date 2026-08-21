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

package com.android.server.updates;

import static com.google.common.truth.Truth.assertThat;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.ConfigUpdate;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Tests for {@link ConfigUpdateInstallReceiver} intent extra parsing and compatibility.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class ConfigUpdateInstallReceiverTest {

    @Rule
    public TemporaryFolder mTempFolder = new TemporaryFolder();

    private Context mContext;
    private File mUpdateDir;
    private File mContentFile;
    private File mVersionFile;

    private static class TestConfigUpdateInstallReceiver extends ConfigUpdateInstallReceiver {
        final CountDownLatch installLatch = new CountDownLatch(1);
        final AtomicInteger installedVersion = new AtomicInteger(-1);
        final AtomicReference<String> installedContent = new AtomicReference<>();

        TestConfigUpdateInstallReceiver(String updateDir, String updateContentPath,
                String updateMetadataPath, String updateVersionPath) {
            super(updateDir, updateContentPath, updateMetadataPath, updateVersionPath);
        }

        @Override
        protected void install(InputStream inputStream, int version) {
            installedVersion.set(version);
            try {
                byte[] bytes = inputStream.readAllBytes();
                installedContent.set(new String(bytes, StandardCharsets.UTF_8));
            } catch (Exception e) {
                installedContent.set(null);
            }
            installLatch.countDown();
        }
    }

    @Before
    public void setUp() throws Exception {
        mContext = ApplicationProvider.getApplicationContext();
        mUpdateDir = mTempFolder.newFolder("updates");
        mContentFile = new File(mUpdateDir, "content.txt");
        mVersionFile = new File(mUpdateDir, "version.txt");

        try (FileOutputStream fos = new FileOutputStream(mContentFile)) {
            fos.write("content_v1".getBytes(StandardCharsets.UTF_8));
        }
        try (FileOutputStream fos = new FileOutputStream(mVersionFile)) {
            fos.write("1\n".getBytes(StandardCharsets.UTF_8));
        }
    }

    private TestConfigUpdateInstallReceiver createReceiver() {
        return new TestConfigUpdateInstallReceiver(
                mUpdateDir.getAbsolutePath(),
                "content.txt",
                "",
                "version.txt");
    }

    @Test
    public void testInstall_withSystemApiExtras() throws Exception {
        TestConfigUpdateInstallReceiver receiver = createReceiver();
        File newContent = mTempFolder.newFile("new_content.txt");
        try (FileOutputStream fos = new FileOutputStream(newContent)) {
            fos.write("content_v2".getBytes(StandardCharsets.UTF_8));
        }

        Intent intent = new Intent();
        intent.setData(Uri.fromFile(newContent));
        intent.putExtra(ConfigUpdate.EXTRA_VERSION, "2");
        intent.putExtra(ConfigUpdate.EXTRA_REQUIRED_HASH, "NONE");

        receiver.onReceive(mContext, intent);
        assertThat(receiver.installLatch.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(receiver.installedVersion.get()).isEqualTo(2);
        assertThat(receiver.installedContent.get()).isEqualTo("content_v2");
    }
}
