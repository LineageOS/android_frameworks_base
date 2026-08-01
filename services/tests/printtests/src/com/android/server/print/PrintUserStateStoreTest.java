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

package com.android.server.print;

import static com.google.common.truth.Truth.assertThat;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.File;

/** Tests for {@link PrintUserStateStore}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class PrintUserStateStoreTest {

    @Rule public final TemporaryFolder mTemporaryFolder = new TemporaryFolder();

    private File mTestStateFile;
    private PrintUserStateStore mStore;

    @Before
    public void setUp() throws Exception {
        mTestStateFile = new File(mTemporaryFolder.newFolder("print"), "print_user_state.xml");
        mStore = new PrintUserStateStore(mTestStateFile);
    }

    @Test
    public void testHasPrintJobsToPrune_whenFileDoesNotExist_returnsFalse() {
        assertThat(mStore.hasPrintJobsToPrune()).isFalse();
    }

    @Test
    public void testWriteHasPrintJobsTrue_createsFileAndReturnsTrue() {
        mStore.writeHasPrintJobs(true);

        assertThat(mTestStateFile.exists()).isTrue();
        assertThat(mStore.hasPrintJobsToPrune()).isTrue();
    }

    @Test
    public void testWriteHasPrintJobs_createsAndDeleteFileCorrectly() {
        mStore.writeHasPrintJobs(true);
        assertThat(mTestStateFile.exists()).isTrue();
        assertThat(mStore.hasPrintJobsToPrune()).isTrue();

        mStore.writeHasPrintJobs(false);
        assertThat(mTestStateFile.exists()).isFalse();
        assertThat(mStore.hasPrintJobsToPrune()).isFalse();
    }

    @Test
    public void testHasPrintJobsToPrune_usesInMemoryCacheAfterInitialRead() {
        mStore.writeHasPrintJobs(true);
        assertThat(mStore.hasPrintJobsToPrune()).isTrue();

        mTestStateFile.delete();
        assertThat(mTestStateFile.exists()).isFalse();

        assertThat(mStore.hasPrintJobsToPrune()).isTrue();
    }

    @Test
    public void testWriteHasPrintJobs_sameValue_suppressesRedundantDiskWrites() {
        mStore.writeHasPrintJobs(true);
        assertThat(mTestStateFile.exists()).isTrue();

        mTestStateFile.delete();
        assertThat(mTestStateFile.exists()).isFalse();

        mStore.writeHasPrintJobs(true);
        assertThat(mTestStateFile.exists()).isFalse();

        mStore.writeHasPrintJobs(false);
        assertThat(mTestStateFile.exists()).isFalse();
        assertThat(mStore.hasPrintJobsToPrune()).isFalse();
    }

    @Test
    public void testHasPrintJobsToPrune_whenFileCorrupted_returnsTrue() throws Exception {
        java.nio.file.Files.writeString(mTestStateFile.toPath(), "invalid xml content");

        PrintUserStateStore freshStore = new PrintUserStateStore(mTestStateFile);
        assertThat(freshStore.hasPrintJobsToPrune()).isTrue();
    }

    @Test
    public void testHasPrintJobsToPrune_whenFileMissingAttribute_returnsTrue() throws Exception {
        java.nio.file.Files.writeString(
                mTestStateFile.toPath(),
                "<?xml version='1.0' encoding='utf-8'?><print-user-state />");

        PrintUserStateStore freshStore = new PrintUserStateStore(mTestStateFile);
        assertThat(freshStore.hasPrintJobsToPrune()).isTrue();
    }
}
