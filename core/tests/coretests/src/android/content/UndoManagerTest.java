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

package android.content;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.os.Parcel;
import android.os.Parcelable;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
@Presubmit
public class UndoManagerTest {

    private static class TestData {
        String mText = "";
        int mCount = 0;
    }

    private static class TestUndoOperation extends UndoOperation<TestData> {
        private String mOldText;
        private String mNewText;
        private int mOldCount;
        private int mNewCount;

        TestUndoOperation(UndoOwner owner, String oldText, String newText,
                int oldCount, int newCount) {
            super(owner);
            mOldText = oldText;
            mNewText = newText;
            mOldCount = oldCount;
            mNewCount = newCount;
        }

        TestUndoOperation(Parcel src, ClassLoader loader) {
            super(src, loader);
            mOldText = src.readString();
            mNewText = src.readString();
            mOldCount = src.readInt();
            mNewCount = src.readInt();
        }

        @Override
        public void commit() {
        }

        @Override
        public void undo() {
            TestData data = getOwnerData();
            if (data != null) {
                data.mText = mOldText;
                data.mCount = mOldCount;
            }
        }

        @Override
        public void redo() {
            TestData data = getOwnerData();
            if (data != null) {
                data.mText = mNewText;
                data.mCount = mNewCount;
            }
        }

        @Override
        public void writeToParcel(Parcel dest, int flags) {
            dest.writeString(mOldText);
            dest.writeString(mNewText);
            dest.writeInt(mOldCount);
            dest.writeInt(mNewCount);
        }

        public static final Parcelable.ClassLoaderCreator<TestUndoOperation> CREATOR =
                new Parcelable.ClassLoaderCreator<TestUndoOperation>() {
                    @Override
                    public TestUndoOperation createFromParcel(Parcel src) {
                        return new TestUndoOperation(src, null);
                    }

                    @Override
                    public TestUndoOperation createFromParcel(Parcel src, ClassLoader loader) {
                        return new TestUndoOperation(src, loader);
                    }

                    @Override
                    public TestUndoOperation[] newArray(int size) {
                        return new TestUndoOperation[size];
                    }
                };
    }

    private UndoManager mUndoManager;
    private TestData mData;
    private UndoOwner mOwner;

    @Before
    public void setUp() {
        mUndoManager = new UndoManager();
        mData = new TestData();
        mOwner = mUndoManager.getOwner("test_tag", mData);
    }

    @Test
    public void testGetOwner() {
        assertNotNull(mOwner);
        assertEquals("test_tag", mOwner.getTag());
        assertEquals(mData, mOwner.getData());
        assertEquals(mOwner, mUndoManager.getOwner("test_tag", mData));
    }

    @Test
    public void testBasicUndoRedo() {
        mData.mText = "first";
        mData.mCount = 1;

        mUndoManager.beginUpdate("Change 1");
        mUndoManager.setUndoLabel("Change 1");
        mUndoManager.addOperation(new TestUndoOperation(mOwner, "", "first", 0, 1),
                UndoManager.MERGE_MODE_NONE);
        mUndoManager.endUpdate();

        assertEquals(1, mUndoManager.countUndos(null));
        assertEquals(0, mUndoManager.countRedos(null));
        assertEquals("Change 1", mUndoManager.getUndoLabel(null).toString());

        // Perform Undo
        assertEquals(1, mUndoManager.undo(null, 1));
        assertEquals("", mData.mText);
        assertEquals(0, mData.mCount);
        assertEquals(0, mUndoManager.countUndos(null));
        assertEquals(1, mUndoManager.countRedos(null));
        assertEquals("Change 1", mUndoManager.getRedoLabel(null).toString());

        // Perform Redo
        assertEquals(1, mUndoManager.redo(null, 1));
        assertEquals("first", mData.mText);
        assertEquals(1, mData.mCount);
        assertEquals(1, mUndoManager.countUndos(null));
        assertEquals(0, mUndoManager.countRedos(null));
    }

    @Test
    public void testMultipleOperationsAndHistory() {
        // State 1
        mData.mText = "1";
        mUndoManager.beginUpdate("Step 1");
        mUndoManager.addOperation(new TestUndoOperation(mOwner, "", "1", 0, 1),
                UndoManager.MERGE_MODE_NONE);
        mUndoManager.endUpdate();

        // State 2
        mData.mText = "2";
        mUndoManager.beginUpdate("Step 2");
        mUndoManager.addOperation(new TestUndoOperation(mOwner, "1", "2", 1, 2),
                UndoManager.MERGE_MODE_NONE);
        mUndoManager.endUpdate();

        // State 3
        mData.mText = "3";
        mUndoManager.beginUpdate("Step 3");
        mUndoManager.addOperation(new TestUndoOperation(mOwner, "2", "3", 2, 3),
                UndoManager.MERGE_MODE_NONE);
        mUndoManager.endUpdate();

        assertEquals(3, mUndoManager.countUndos(null));

        // Undo 2 states sequentially
        assertEquals(1, mUndoManager.undo(null, 1));
        assertEquals("2", mData.mText);
        assertEquals(2, mUndoManager.countUndos(null));
        assertEquals(1, mUndoManager.countRedos(null));

        assertEquals(1, mUndoManager.undo(null, 1));
        assertEquals("1", mData.mText);
        assertEquals(1, mUndoManager.countUndos(null));
        assertEquals(2, mUndoManager.countRedos(null));

        // Redo 1 state
        assertEquals(1, mUndoManager.redo(null, 1));
        assertEquals("2", mData.mText);
        assertEquals(2, mUndoManager.countUndos(null));
        assertEquals(1, mUndoManager.countRedos(null));

        // Add a new update - redos should be cleared
        mData.mText = "new";
        mUndoManager.beginUpdate("Step New");
        mUndoManager.addOperation(new TestUndoOperation(mOwner, "2", "new", 2, 4),
                UndoManager.MERGE_MODE_NONE);
        mUndoManager.endUpdate();

        assertEquals(3, mUndoManager.countUndos(null));
        assertEquals(0, mUndoManager.countRedos(null));
    }

    @Test
    public void testMultipleOwners() {
        TestData data2 = new TestData();
        UndoOwner owner2 = mUndoManager.getOwner("test_tag_2", data2);

        // State with owner 1
        mData.mText = "owner1_val";
        mUndoManager.beginUpdate("Owner 1 Action");
        mUndoManager.addOperation(new TestUndoOperation(mOwner, "", "owner1_val", 0, 1),
                UndoManager.MERGE_MODE_NONE);
        mUndoManager.endUpdate();

        // State with owner 2
        data2.mText = "owner2_val";
        mUndoManager.beginUpdate("Owner 2 Action");
        mUndoManager.addOperation(new TestUndoOperation(owner2, "", "owner2_val", 0, 1),
                UndoManager.MERGE_MODE_NONE);
        mUndoManager.endUpdate();

        UndoOwner[] filter1 = new UndoOwner[] { mOwner };
        UndoOwner[] filter2 = new UndoOwner[] { owner2 };

        assertEquals(2, mUndoManager.countUndos(null));
        assertEquals(1, mUndoManager.countUndos(filter1));
        assertEquals(1, mUndoManager.countUndos(filter2));

        // Undo only owner 2
        assertEquals(1, mUndoManager.undo(filter2, 1));
        assertEquals("", data2.mText);
        assertEquals("owner1_val", mData.mText);

        // Undo only owner 1
        assertEquals(1, mUndoManager.undo(filter1, 1));
        assertEquals("", mData.mText);
    }

    @Test
    public void testSaveAndRestoreInstanceState() {
        mData.mText = "saved_val";
        mData.mCount = 42;

        mUndoManager.beginUpdate("Saved State");
        mUndoManager.setUndoLabel("Saved State");
        mUndoManager.addOperation(new TestUndoOperation(mOwner, "initial", "saved_val", 0, 42),
                UndoManager.MERGE_MODE_NONE);
        mUndoManager.endUpdate();

        Parcel parcel = Parcel.obtain();
        try {
            mUndoManager.saveInstanceState(parcel);
            parcel.setDataPosition(0);

            UndoManager restoredManager = new UndoManager();
            restoredManager.restoreInstanceState(parcel, getClass().getClassLoader());

            // Reconnect data to restored owner
            UndoOwner restoredOwner = restoredManager.getOwner("test_tag", mData);
            assertNotNull(restoredOwner);

            assertEquals(1, restoredManager.countUndos(null));
            assertEquals("Saved State", restoredManager.getUndoLabel(null).toString());

            // Perform undo on restored manager
            assertEquals(1, restoredManager.undo(null, 1));
            assertEquals("initial", mData.mText);
            assertEquals(0, mData.mCount);
        } finally {
            parcel.recycle();
        }
    }

    @Test
    public void testForgetUndosAndRedos() {
        mUndoManager.beginUpdate("Action 1");
        mUndoManager.addOperation(new TestUndoOperation(mOwner, "0", "1", 0, 1),
                UndoManager.MERGE_MODE_NONE);
        mUndoManager.endUpdate();

        mUndoManager.beginUpdate("Action 2");
        mUndoManager.addOperation(new TestUndoOperation(mOwner, "1", "2", 1, 2),
                UndoManager.MERGE_MODE_NONE);
        mUndoManager.endUpdate();

        mUndoManager.undo(null, 1);
        assertEquals(1, mUndoManager.countUndos(null));
        assertEquals(1, mUndoManager.countRedos(null));

        mUndoManager.forgetUndos(null, -1);
        assertEquals(0, mUndoManager.countUndos(null));
        assertEquals(1, mUndoManager.countRedos(null));

        mUndoManager.forgetRedos(null, -1);
        assertEquals(0, mUndoManager.countRedos(null));
    }
}
