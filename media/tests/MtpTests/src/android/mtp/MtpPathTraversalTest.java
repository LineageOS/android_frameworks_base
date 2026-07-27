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

package android.mtp;

import android.os.FileUtils;
import android.os.UserHandle;
import android.os.storage.StorageVolume;
import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.io.File;
import java.io.IOException;

@RunWith(JUnit4.class)
public class MtpPathTraversalTest {
    private static final String TAG = MtpPathTraversalTest.class.getSimpleName();
    private static final String TEMP_DIR = InstrumentationRegistry.getContext().getFilesDir()
            + "/" + TAG + "/";
    private static final File TEMP_DIR_FILE = new File(TEMP_DIR);

    private MtpStorageManager manager;
    private File storageDir;
    private MtpStorage mtpStorage;

    @Before
    public void before() {
        FileUtils.deleteContentsAndDir(TEMP_DIR_FILE);
        Assert.assertTrue(TEMP_DIR_FILE.mkdir());
        storageDir = new File(TEMP_DIR_FILE, "storage");
        Assert.assertTrue(storageDir.mkdir());

        StorageVolume storageVolume = new StorageVolume("1", storageDir, storageDir,
                "", true, false, true, false, false, -1, UserHandle.CURRENT, null, "", "");

        manager = new MtpStorageManager(new MtpStorageManager.MtpNotifier() {
            @Override public void sendObjectAdded(int id) {}
            @Override public void sendObjectRemoved(int id) {}
            @Override public void sendObjectInfoChanged(int id) {}
        }, null);

        mtpStorage = manager.addMtpStorage(storageVolume, () -> false);
    }

    @After
    public void after() {
        manager.close();
        FileUtils.deleteContentsAndDir(TEMP_DIR_FILE);
    }

    private MtpStorageManager.MtpObject createTestObject(String fileName) throws IOException {
        File file = new File(storageDir, fileName);
        Assert.assertTrue(file.createNewFile());
        manager.getObjects(0xFFFFFFFF, 0, mtpStorage.getStorageId());
        MtpStorageManager.MtpObject obj = manager.getByPath(file.getPath());
        Assert.assertNotNull(obj);
        return obj;
    }

    @Test
    @SmallTest
    public void testBeginRenameObject_validName() throws IOException {
        MtpStorageManager.MtpObject obj = createTestObject("test.txt");
        Assert.assertTrue(manager.beginRenameObject(obj, "valid.txt"));
        Assert.assertEquals("valid.txt", obj.getName());
    }

    @Test
    @SmallTest
    public void testBeginRenameObject_validDoubleDot() throws IOException {
        MtpStorageManager.MtpObject obj = createTestObject("test.txt");
        Assert.assertTrue(manager.beginRenameObject(obj, "test..file"));
        Assert.assertEquals("test..file", obj.getName());
    }

    @Test
    @SmallTest
    public void testBeginRenameObject_dot() throws IOException {
        MtpStorageManager.MtpObject obj = createTestObject("test.txt");
        Assert.assertFalse(manager.beginRenameObject(obj, "."));
        Assert.assertEquals("test.txt", obj.getName());
    }

    @Test
    @SmallTest
    public void testBeginRenameObject_dotDot() throws IOException {
        MtpStorageManager.MtpObject obj = createTestObject("test.txt");
        Assert.assertFalse(manager.beginRenameObject(obj, ".."));
        Assert.assertEquals("test.txt", obj.getName());
    }

    @Test
    @SmallTest
    public void testBeginRenameObject_slash() throws IOException {
        MtpStorageManager.MtpObject obj = createTestObject("test.txt");
        Assert.assertFalse(manager.beginRenameObject(obj, "subdir/file.txt"));
        Assert.assertEquals("test.txt", obj.getName());
    }

    @Test
    @SmallTest
    public void testBeginRenameObject_pathTraversal() throws IOException {
        MtpStorageManager.MtpObject obj = createTestObject("test.txt");
        Assert.assertFalse(manager.beginRenameObject(obj, "../../traversal.txt"));
        Assert.assertEquals("test.txt", obj.getName());
    }
}
