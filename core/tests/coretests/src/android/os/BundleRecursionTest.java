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

package android.os;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.platform.test.annotations.Presubmit;
import android.platform.test.ravenwood.RavenwoodRule;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * Unit tests for recursion depth limiting in {@link Bundle} and {@link PersistableBundle}.
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class BundleRecursionTest {
    @Rule
    public final RavenwoodRule mRavenwood = new RavenwoodRule();

    @Test(expected = IOException.class)
    public void testSaveAndRestoreDeeplyNestedPersistableBundle_throwsIOException()
            throws Exception {
        PersistableBundle root = new PersistableBundle();
        PersistableBundle current = root;
        for (int i = 0; i < 200; i++) {
            PersistableBundle next = new PersistableBundle();
            current.putPersistableBundle("key", next);
            current = next;
        }

        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        root.writeToStream(outputStream);

        ByteArrayInputStream inputStream = new ByteArrayInputStream(outputStream.toByteArray());
        PersistableBundle.readFromStream(inputStream);
    }

    @Test(expected = IOException.class)
    public void testReadDeeplyNestedPersistableBundleXml_throwsIOException() throws Exception {
        StringBuilder xmlBuilder = new StringBuilder();
        xmlBuilder.append("<bundle>");
        for (int i = 0; i < 200; i++) {
            xmlBuilder.append("<pbundle_as_map name=\"key\">");
        }
        xmlBuilder.append("<string name=\"innerKey\">value</string>");
        for (int i = 0; i < 200; i++) {
            xmlBuilder.append("</pbundle_as_map>");
        }
        xmlBuilder.append("</bundle>");

        ByteArrayInputStream inputStream = new ByteArrayInputStream(
                xmlBuilder.toString().getBytes(StandardCharsets.UTF_8));
        PersistableBundle.readFromStream(inputStream);
    }

    @Test
    public void testDeepCopyDeeplyNestedPersistableBundle_doesNotStackOverflow() {
        PersistableBundle root = new PersistableBundle();
        PersistableBundle current = root;
        for (int i = 0; i < 200; i++) {
            PersistableBundle next = new PersistableBundle();
            current.putPersistableBundle("key", next);
            current = next;
        }

        PersistableBundle copy = root.deepCopy();
        assertNotNull(copy);
    }

    @Test
    public void testDeepCopyDeeplyNestedBundle_doesNotStackOverflow() {
        Bundle root = new Bundle();
        Bundle current = root;
        for (int i = 0; i < 200; i++) {
            Bundle next = new Bundle();
            current.putBundle("key", next);
            current = next;
        }

        Bundle copy = root.deepCopy();
        assertNotNull(copy);
    }

    @Test
    public void testDeepCopyBundle_dropsEntriesBeyondMaxDepth() {
        Bundle root = new Bundle();
        Bundle current = root;
        for (int i = 0; i < 110; i++) {
            Bundle next = new Bundle();
            current.putBundle("key", next);
            current = next;
        }
        current.putString("leafKey", "leafValue");

        Bundle copy = root.deepCopy();
        assertNotNull(copy);

        // Traverse down the copy: levels 1 to 101 exist; the inner bundle at level 102 is null
        Bundle cursor = copy;
        for (int depth = 1; depth <= 101; depth++) {
            Bundle next = cursor.getBundle("key");
            assertNotNull("Expected non-null bundle at depth " + depth, next);
            cursor = next;
        }
        // At depth 101, deepCopyValue returned null for nested entries
        assertNull("Expected null bundle beyond MAX_NESTED_BUNDLE_DEPTH",
                cursor.getBundle("key"));
    }

    @Test
    public void testDeepCopy_deeplyNestedArrayListOfBundles() {
        Bundle root = new Bundle();
        ArrayList<Object> currentList = new ArrayList<>();
        root.putParcelableArrayList("list", (ArrayList) currentList);

        for (int i = 0; i < 50; i++) {
            ArrayList<Object> nextList = new ArrayList<>();
            Bundle innerBundle = new Bundle();
            innerBundle.putString("innerKey", "val" + i);
            nextList.add(innerBundle);
            currentList.add(nextList);
            currentList = nextList;
        }

        Bundle copy = root.deepCopy();
        assertNotNull(copy);
    }

    @Test
    public void testDeepCopy_mixedBundleAndPersistableBundle() {
        Bundle root = new Bundle();
        Bundle current = root;

        for (int i = 0; i < 25; i++) {
            Bundle nextBundle = new Bundle();
            PersistableBundle pBundle = new PersistableBundle();
            pBundle.putString("pKey", "pVal" + i);
            nextBundle.putParcelable("pBundleKey", pBundle);
            current.putBundle("key", nextBundle);
            current = nextBundle;
        }

        Bundle copy = root.deepCopy();
        assertNotNull(copy);
    }

    @Test
    public void testCopyConstructor_deeplyNestedBundle_doesNotStackOverflow() {
        Bundle root = new Bundle();
        Bundle current = root;
        for (int i = 0; i < 200; i++) {
            Bundle next = new Bundle();
            current.putBundle("key", next);
            current = next;
        }

        Bundle copy = new Bundle(root);
        assertNotNull(copy);
    }

    @Test
    public void testCopyConstructor_deeplyNestedPersistableBundle_doesNotStackOverflow() {
        PersistableBundle root = new PersistableBundle();
        PersistableBundle current = root;
        for (int i = 0; i < 200; i++) {
            PersistableBundle next = new PersistableBundle();
            current.putPersistableBundle("key", next);
            current = next;
        }

        PersistableBundle copy = new PersistableBundle(root);
        assertNotNull(copy);
    }
}
