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

package com.android.internal.os;

import static com.google.common.truth.Truth.assertThat;

import android.os.FileUtils;
import android.os.Process;
import android.platform.test.annotations.DisabledOnRavenwood;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.os.MemcgProcMemoryUtil.MemcgMemoryStatSnapshot;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.file.Files;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class MemcgProcMemoryUtilTest {

    private File mCgroupDirectory;

    @Before
    public void setUp() throws Exception {
        mCgroupDirectory = Files.createTempDirectory("MemcgProcMemoryUtilTest").toFile();
    }

    @After
    public void tearDown() throws Exception {
        FileUtils.deleteContentsAndDir(mCgroupDirectory);
    }

    @Test
    public void testIsMemcgV2Supported_matchesDefaultCgroupRoot() {
        assertThat(MemcgProcMemoryUtil.isMemcgV2Supported())
                .isEqualTo(MemcgProcMemoryUtil.isMemcgV2Supported("/sys/fs/cgroup"));
    }

    @Test
    public void testIsMemcgV2Supported_supportedWhenBothDirsAndMemoryInSubtreeControl()
            throws Exception {
        File appsDir = new File(mCgroupDirectory, "apps");
        File systemDir = new File(mCgroupDirectory, "system");
        assertThat(appsDir.mkdir()).isTrue();
        assertThat(systemDir.mkdir()).isTrue();
        File subtreeControl = new File(mCgroupDirectory, "cgroup.subtree_control");
        Files.writeString(subtreeControl.toPath(), "cpu memory io");
        assertThat(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()))
                .isTrue();
    }

    @Test
    public void testIsMemcgV2Supported_notSupportedWhenFilesMissing() {
        assertThat(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()))
                .isFalse();
    }

    @Test
    public void testIsMemcgV2Supported_notSupportedWhenOnlyOneCgroupDirExists()
            throws Exception {
        File appsDir = new File(mCgroupDirectory, "apps");
        assertThat(appsDir.mkdir()).isTrue();
        File subtreeControl = new File(mCgroupDirectory, "cgroup.subtree_control");
        Files.writeString(subtreeControl.toPath(), "cpu memory io");
        assertThat(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()))
                .isFalse();
    }

    @Test
    public void testIsMemcgV2Supported_notSupportedWhenMemoryOnlyInControllers()
            throws Exception {
        File appsDir = new File(mCgroupDirectory, "apps");
        File systemDir = new File(mCgroupDirectory, "system");
        assertThat(appsDir.mkdir()).isTrue();
        assertThat(systemDir.mkdir()).isTrue();
        File controllers = new File(mCgroupDirectory, "cgroup.controllers");
        Files.writeString(controllers.toPath(), "cpu memory io");
        assertThat(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()))
                .isFalse();
    }

    @Test
    public void testIsMemcgV2Supported_notSupportedWhenSubtreeControlLacksMemory()
            throws Exception {
        File appsDir = new File(mCgroupDirectory, "apps");
        File systemDir = new File(mCgroupDirectory, "system");
        assertThat(appsDir.mkdir()).isTrue();
        assertThat(systemDir.mkdir()).isTrue();
        File subtreeControl = new File(mCgroupDirectory, "cgroup.subtree_control");
        Files.writeString(subtreeControl.toPath(), "cpu io");
        assertThat(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()))
                .isFalse();
    }

    @Test
    public void testIsMemcgV2Supported_notSupportedWhenSubtreeControlReadFails()
            throws Exception {
        File appsDir = new File(mCgroupDirectory, "apps");
        File systemDir = new File(mCgroupDirectory, "system");
        assertThat(appsDir.mkdir()).isTrue();
        assertThat(systemDir.mkdir()).isTrue();
        File subtreeControl = new File(mCgroupDirectory, "cgroup.subtree_control");
        assertThat(subtreeControl.mkdir()).isTrue();
        assertThat(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()))
                .isFalse();
    }

    @Test
    public void testGetUidCgroupPath_coreUid() {
        assertThat(MemcgProcMemoryUtil.getUidCgroupPath(Process.SYSTEM_UID))
                .isEqualTo("system/uid_1000/");
    }

    @Test
    public void testGetUidCgroupPath_appUid() {
        assertThat(MemcgProcMemoryUtil.getUidCgroupPath(10001))
                .isEqualTo("apps/uid_10001/");
    }

    @Test
    public void testGetCgroupPath() {
        assertThat(MemcgProcMemoryUtil.getCgroupPath(10001, 1234))
                .isEqualTo("apps/uid_10001/pid_1234/");
    }

    @Test
    public void testGetCgroupPath_coreUid() {
        assertThat(MemcgProcMemoryUtil.getCgroupPath(Process.SYSTEM_UID, 1000))
                .isEqualTo("system/uid_1000/pid_1000/");
    }

    @Test
    public void testReadMemcgUidStatSnapshot_defaultRoot_nonExistentUidReturnsNull() {
        MemcgMemoryStatSnapshot snapshot = MemcgProcMemoryUtil.readMemcgUidStatSnapshot(99999);
        assertThat(snapshot).isNull();
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Process.class)
    public void testReadMemcgUidStatSnapshot_success() throws Exception {
        File uidDir = new File(mCgroupDirectory, "apps/uid_10001");
        assertThat(uidDir.mkdirs()).isTrue();
        File statFile = new File(uidDir, "memory.stat");
        Files.writeString(statFile.toPath(), """
                anon 1048576
                file 2097152
                kernel 3145728
                shmem 4194304
                file_mapped 5242880
                pgmajfault 100
                pgscan_direct 200
                """);
        File swapFile = new File(uidDir, "memory.swap.current");
        Files.writeString(swapFile.toPath(), "1048576\n");
        File eventsFile = new File(uidDir, "memory.events");
        Files.writeString(eventsFile.toPath(), "high 42\n");

        MemcgMemoryStatSnapshot snapshot = MemcgProcMemoryUtil.readMemcgUidStatSnapshot(
                mCgroupDirectory.getAbsolutePath(), 10001);
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.anonInKiloBytes).isEqualTo(1024);
        assertThat(snapshot.fileInKiloBytes).isEqualTo(2048);
        assertThat(snapshot.totalKernelInKiloBytes).isEqualTo(3072);
        assertThat(snapshot.shmemInKiloBytes).isEqualTo(4096);
        assertThat(snapshot.fileMappedInKiloBytes).isEqualTo(5120);
        assertThat(snapshot.majorPageFaultCount).isEqualTo(100);
        assertThat(snapshot.directPageScanCount).isEqualTo(200);
        assertThat(snapshot.memorySwapInKiloBytes).isEqualTo(1024);
        assertThat(snapshot.memoryHighCount).isEqualTo(42);
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Process.class)
    public void testReadMemcgUidStatSnapshot_coreUidSuccess() throws Exception {
        File uidDir = new File(mCgroupDirectory, "system/uid_1000");
        assertThat(uidDir.mkdirs()).isTrue();
        File statFile = new File(uidDir, "memory.stat");
        Files.writeString(statFile.toPath(), """
                anon 2097152
                file 4194304
                kernel 1048576
                shmem 1048576
                file_mapped 2097152
                pgmajfault 50
                pgscan_direct 150
                """);
        File swapFile = new File(uidDir, "memory.swap.current");
        Files.writeString(swapFile.toPath(), "2097152\n");
        File eventsFile = new File(uidDir, "memory.events");
        Files.writeString(eventsFile.toPath(), "high 10\n");

        MemcgMemoryStatSnapshot snapshot = MemcgProcMemoryUtil.readMemcgUidStatSnapshot(
                mCgroupDirectory.getAbsolutePath(), Process.SYSTEM_UID);
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.anonInKiloBytes).isEqualTo(2048);
        assertThat(snapshot.fileInKiloBytes).isEqualTo(4096);
        assertThat(snapshot.totalKernelInKiloBytes).isEqualTo(1024);
        assertThat(snapshot.shmemInKiloBytes).isEqualTo(1024);
        assertThat(snapshot.fileMappedInKiloBytes).isEqualTo(2048);
        assertThat(snapshot.majorPageFaultCount).isEqualTo(50);
        assertThat(snapshot.directPageScanCount).isEqualTo(150);
        assertThat(snapshot.memorySwapInKiloBytes).isEqualTo(2048);
        assertThat(snapshot.memoryHighCount).isEqualTo(10);
    }

    @Test
    @DisabledOnRavenwood(blockedBy = Process.class)
    public void testReadMemcgUidStatSnapshot_missingSwapFileReturnsNull() throws Exception {
        File uidDir = new File(mCgroupDirectory, "apps/uid_10001");
        assertThat(uidDir.mkdirs()).isTrue();
        File statFile = new File(uidDir, "memory.stat");
        Files.writeString(statFile.toPath(), "anon 1048576\n");

        MemcgMemoryStatSnapshot snapshot = MemcgProcMemoryUtil.readMemcgUidStatSnapshot(
                mCgroupDirectory.getAbsolutePath(), 10001);
        assertThat(snapshot).isNull();
    }

    @Test
    public void testReadMemcgUidStatSnapshot_nonExistentDirectoryReturnsNull() {
        MemcgMemoryStatSnapshot snapshot = MemcgProcMemoryUtil.readMemcgUidStatSnapshot(
                mCgroupDirectory.getAbsolutePath(), 10001);
        assertThat(snapshot).isNull();
    }
}
