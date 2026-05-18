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

package com.android.server.wm;

import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.content.pm.ActivityInfo.PERSIST_ACROSS_REBOOTS;
import static android.content.pm.ActivityInfo.PERSIST_NEVER;

import static com.android.server.wm.TaskPersister.TASKS_DIRNAME;
import static com.android.server.wm.TaskPersister.TASK_FILENAME_SUFFIX;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.FileUtils;
import android.os.Parcel;
import android.os.PersistableBundle;

import androidx.test.filters.MediumTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;


/**
 * Tests for {@link TaskPersister} size limits on save and load.
 *
 * Build/Install/Run:
 *  atest WmTests:TaskPersistenceLimitsTest
 */
@MediumTest
@RunWith(WindowTestRunner.class)
public class TaskPersistenceLimitsTest extends WindowTestsBase {

    private File mTestDir;
    private File mUserTasksDir;
    private TaskPersister mTaskPersister;
    private Task mTask;

    @Before
    public void setUp() throws Exception {
        super.setUpBase();

        // Create a isolated test directory for file I/O
        mTestDir = new File(mContext.getFilesDir(), "persistence_limits_test");
        if (!mTestDir.exists()) {
            mTestDir.mkdirs();
        }

        mUserTasksDir = new File(mTestDir, mContext.getUserId() + "/" + TASKS_DIRNAME);
        if (!mUserTasksDir.exists()) {
            mUserTasksDir.mkdirs();
        }

        // Instantiate TaskPersister with the injected spied mAtm and test directory
        mTaskPersister = new TaskPersister(mTestDir, mAtm, userId -> mUserTasksDir);

        // Reuse parameters: create a default task for testing
        mTask = createTask(mDisplayContent, WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD);
        mTask.isPersistable = true;
        mTask.inRecents = true;
    }

    @After
    public void tearDown() throws Exception {
        // Clean up test directory
        if (mTestDir != null && mTestDir.exists()) {
            FileUtils.deleteContents(mTestDir);
            mTestDir.delete();
        }
        super.tearDown();
    }


    private PersistableBundle createLargeBundle(int numLongs) {
        PersistableBundle bundle = new PersistableBundle();
        final long[] longArray = new long[numLongs];
        Arrays.fill(longArray, Long.MAX_VALUE);
        bundle.putLongArray("big_key", longArray);
        return bundle;
    }

    /**
     * Verifies that a task with a small PersistableBundle generates XML data and saves to file.
     */
    @Test
    public void testTaskPersisterWriteTaskFile() throws Exception {
        PersistableBundle smallBundle = new PersistableBundle();
        smallBundle.putString("key", "small_value");
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(mTask)
                .setPersistentState(makeParcelledBundle(smallBundle))
                .build();
        activity.info.persistableMode = PERSIST_ACROSS_REBOOTS;

        final TaskPersister.TaskWriteQueueItem taskWriteQueueItem =
                new TaskPersister.TaskWriteQueueItem(mTask, mAtm, mUserTasksDir);
        final byte[] data = taskWriteQueueItem.writeTaskToXmlDataIfValid();
        assertNotNull(data);

        File file = null;
        try {
            file = taskWriteQueueItem.saveXmlDataToFile(data);
            assertNotNull(file);
            assertTrue(file.exists());
        } finally {
            if (file != null) {
                file.delete();
            }
        }
    }

    /**
     * Verifies that a task with a PersistableBundle exceeding 2.5 MB returns null XML data on save.
     */
    @Test
    public void testTaskPersisterWriteTaskFile_tooLargePersistState_earlyReturn() {
        PersistableBundle hugeBundle = createLargeBundle(400000);
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(mTask)
                .setPersistentState(makeParcelledBundle(hugeBundle))
                .build();
        activity.info.persistableMode = PERSIST_ACROSS_REBOOTS;

        final TaskPersister.TaskWriteQueueItem taskWriteQueueItem =
                new TaskPersister.TaskWriteQueueItem(mTask, mAtm, mUserTasksDir);
        final byte[] data = taskWriteQueueItem.writeTaskToXmlDataIfValid();
        assertNull(data);
    }

    /**
     * Verifies that multiple activities in a task exceeding cumulative 2.5 MB
     * return null XML data on save.
     */
    @Test
    public void testTaskPersisterWriteTaskFile_cumulativeTooLarge() {
        PersistableBundle bundle = createLargeBundle(200000); // ~1.6MB
        final ActivityRecord activity1 = new ActivityBuilder(mAtm)
                .setTask(mTask)
                .setPersistentState(makeParcelledBundle(bundle))
                .build();
        activity1.info.persistableMode = PERSIST_ACROSS_REBOOTS;

        final TaskPersister.TaskWriteQueueItem taskWriteQueueItem =
                new TaskPersister.TaskWriteQueueItem(mTask, mAtm, mUserTasksDir);
        byte[] data = taskWriteQueueItem.writeTaskToXmlDataIfValid();
        assertNotNull(data);

        File file = null;
        try {
            file = taskWriteQueueItem.saveXmlDataToFile(data);
            assertNotNull(file);
            assertTrue(file.exists());
        } finally {
            if (file != null) {
                file.delete();
            }
        }

        // To test cumulative size exceeding limit with multiple activities,
        // we create a new task and add two fresh activities to it.
        // This avoids modifying activity1's state in place after it has been unparcelled.
        Task task2 = createTask(mDisplayContent, WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD);
        task2.isPersistable = true;
        task2.inRecents = true;

        final ActivityRecord act1 = new ActivityBuilder(mAtm)
                .setTask(task2)
                .setPersistentState(makeParcelledBundle(bundle))
                .build();
        act1.info.persistableMode = PERSIST_ACROSS_REBOOTS;

        final ActivityRecord act2 = new ActivityBuilder(mAtm)
                .setTask(task2)
                .setPersistentState(makeParcelledBundle(bundle))
                .build();
        act2.info.persistableMode = PERSIST_ACROSS_REBOOTS;

        final TaskPersister.TaskWriteQueueItem taskWriteQueueItem2 =
                new TaskPersister.TaskWriteQueueItem(task2, mAtm, mUserTasksDir);
        data = taskWriteQueueItem2.writeTaskToXmlDataIfValid();
        assertNull(data);
    }

    /**
     * Verifies that a task file exceeding 5 MB returns null when saving to file.
     */
    @Test
    public void testTaskFileSizeLimit_Save_earlyReturn() throws Exception {
        PersistableBundle hugeBundle = createLargeBundle(400000);
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(mTask)
                .setPersistentState(makeParcelledBundle(hugeBundle))
                .build();
        activity.info.persistableMode = PERSIST_ACROSS_REBOOTS;

        final TaskPersister.TaskWriteQueueItem taskWriteQueueItem =
                new TaskPersister.TaskWriteQueueItem(mTask, mAtm, mUserTasksDir);
        final byte[] data = taskWriteQueueItem.saveToXml(mTask);

        File file = null;
        try {
            file = taskWriteQueueItem.saveXmlDataToFile(data);
            assertNull(file);
        } finally {
            if (file != null) {
                file.delete();
            }
        }
    }

    /**
     * Verifies that non-persistable activities are skipped and do not cause the
     * file size to exceed the limit.
     */
    @Test
    public void testTaskPersister_saveXmlDataToFile_activityNotPersistable() throws Exception {
        PersistableBundle hugeBundle = createLargeBundle(400000);
        final ActivityRecord activity = new ActivityBuilder(mAtm)
                .setTask(mTask)
                .setPersistentState(makeParcelledBundle(hugeBundle))
                .build();

        final TaskPersister.TaskWriteQueueItem taskWriteQueueItem =
                new TaskPersister.TaskWriteQueueItem(mTask, mAtm, mUserTasksDir);
        final byte[] data = taskWriteQueueItem.saveToXml(mTask);
        File file = null;
        try {
            file = taskWriteQueueItem.saveXmlDataToFile(data);
            assertNotNull(file);
            assertTrue(file.exists());
        } finally {
            if (file != null) {
                file.delete();
            }
        }
    }

    /**
     * Verifies that a task file exceeding 5 MB is dropped on load.
     */
    @Test
    public void testTaskFileSizeLimit_Load_earlyReturn() throws Exception {
        final int taskId = 123;
        File dummyFile = new File(mUserTasksDir, taskId + TASK_FILENAME_SUFFIX);
        try {
            // Write 5.1 MB of garbage bytes
            byte[] dummyData = new byte[(int) (5.1 * 1024 * 1024)];
            Files.write(dummyFile.toPath(), dummyData);

            mTaskPersister.loadTasksForUser(0);
            assertFalse("Bad file should be deleted", dummyFile.exists());
        } finally {
            if (dummyFile.exists()) {
                dummyFile.delete();
            }
        }
    }

    /**
     * Verifies that a task can be saved to XML even if it contains a persistent activity
     * with a small bundle at the top, a non-persistent activity in the middle, and a persistent
     * activity with a large bundle at the bottom. The iteration should stop at the middle
     * non-persistent activity, saving the top activity but ignoring the large bundle at the bottom.
     */
    @Test
    public void testTaskPersisterWriteTaskFile_topNonPersistent_bottomLargeBundle_notDropped() {
        // Bottom activity: persistent, with a large bundle (3MB > 2.5MB limit)
        PersistableBundle largeBundle = createLargeBundle(380000); // ~3.04 MB
        final ActivityRecord bottomActivity = new ActivityBuilder(mAtm)
                .setTask(mTask)
                .setPersistentState(makeParcelledBundle(largeBundle))
                .build();
        bottomActivity.info.persistableMode = PERSIST_ACROSS_REBOOTS;

        // Middle activity: non-persistent
        final ActivityRecord middleActivity = new ActivityBuilder(mAtm)
                .setTask(mTask)
                .build();
        middleActivity.info.persistableMode = PERSIST_NEVER;

        // Top activity: persistent, with a small bundle
        PersistableBundle smallBundle = new PersistableBundle();
        smallBundle.putString("key", "small_value");
        final ActivityRecord topActivity = new ActivityBuilder(mAtm)
                .setTask(mTask)
                .setPersistentState(makeParcelledBundle(smallBundle))
                .build();
        topActivity.info.persistableMode = PERSIST_ACROSS_REBOOTS;

        final TaskPersister.TaskWriteQueueItem taskWriteQueueItem =
                new TaskPersister.TaskWriteQueueItem(mTask, mAtm, mUserTasksDir);
        final byte[] data = taskWriteQueueItem.writeTaskToXmlDataIfValid();

        // Should NOT be null because we stopped at the middle non-persistent activity
        // and didn't count the large bundle below.
        assertNotNull(data);

        File file = null;
        try {
            file = taskWriteQueueItem.saveXmlDataToFile(data);
            assertNotNull(file);
            assertTrue(file.exists());
        } finally {
            if (file != null) {
                file.delete();
            }
        }
    }

    private PersistableBundle makeParcelledBundle(PersistableBundle bundle) {
        Parcel p = Parcel.obtain();
        try {
            bundle.writeToParcel(p, 0);
            p.setDataPosition(0);
            return PersistableBundle.CREATOR.createFromParcel(p);
        } finally {
            p.recycle();
        }
    }

}
