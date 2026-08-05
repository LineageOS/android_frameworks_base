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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.FileUtils;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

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
        assertEquals(
                MemcgProcMemoryUtil.isMemcgV2Supported("/sys/fs/cgroup"),
                MemcgProcMemoryUtil.isMemcgV2Supported());
    }

    @Test
    public void testIsMemcgV2Supported_supportedWhenBothDirsAndMemoryInSubtreeControl()
            throws Exception {
        File appsDir = new File(mCgroupDirectory, "apps");
        File systemDir = new File(mCgroupDirectory, "system");
        assertTrue(appsDir.mkdir());
        assertTrue(systemDir.mkdir());
        File subtreeControl = new File(mCgroupDirectory, "cgroup.subtree_control");
        Files.writeString(subtreeControl.toPath(), "cpu memory io");
        assertTrue(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()));
    }

    @Test
    public void testIsMemcgV2Supported_notSupportedWhenFilesMissing() {
        assertFalse(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()));
    }

    @Test
    public void testIsMemcgV2Supported_notSupportedWhenOnlyOneCgroupDirExists()
            throws Exception {
        File appsDir = new File(mCgroupDirectory, "apps");
        assertTrue(appsDir.mkdir());
        File subtreeControl = new File(mCgroupDirectory, "cgroup.subtree_control");
        Files.writeString(subtreeControl.toPath(), "cpu memory io");
        assertFalse(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()));
    }

    @Test
    public void testIsMemcgV2Supported_notSupportedWhenMemoryOnlyInControllers()
            throws Exception {
        File appsDir = new File(mCgroupDirectory, "apps");
        File systemDir = new File(mCgroupDirectory, "system");
        assertTrue(appsDir.mkdir());
        assertTrue(systemDir.mkdir());
        File controllers = new File(mCgroupDirectory, "cgroup.controllers");
        Files.writeString(controllers.toPath(), "cpu memory io");
        assertFalse(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()));
    }

    @Test
    public void testIsMemcgV2Supported_notSupportedWhenSubtreeControlLacksMemory()
            throws Exception {
        File appsDir = new File(mCgroupDirectory, "apps");
        File systemDir = new File(mCgroupDirectory, "system");
        assertTrue(appsDir.mkdir());
        assertTrue(systemDir.mkdir());
        File subtreeControl = new File(mCgroupDirectory, "cgroup.subtree_control");
        Files.writeString(subtreeControl.toPath(), "cpu io");
        assertFalse(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()));
    }

    @Test
    public void testIsMemcgV2Supported_notSupportedWhenSubtreeControlReadFails()
            throws Exception {
        File appsDir = new File(mCgroupDirectory, "apps");
        File systemDir = new File(mCgroupDirectory, "system");
        assertTrue(appsDir.mkdir());
        assertTrue(systemDir.mkdir());
        File subtreeControl = new File(mCgroupDirectory, "cgroup.subtree_control");
        assertTrue(subtreeControl.mkdir());
        assertFalse(MemcgProcMemoryUtil.isMemcgV2Supported(mCgroupDirectory.getAbsolutePath()));
    }
}
