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

package com.android.server.companion.datatransfer.continuity.universalclipboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import android.net.Uri;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.FileNotFoundException;

@Presubmit
@SmallTest
@RunWith(AndroidJUnit4.class)
public class UniversalClipboardFileProviderTest {

    private UniversalClipboardFileProvider mProvider;
    private Uri mBaseUri;

    @Before
    public void setUp() {
        mProvider = new UniversalClipboardFileProvider();
        mBaseUri = Uri.parse("content://" + UniversalClipboardFileProvider.AUTHORITY);
    }

    @Test
    public void testOpenFile_writeMode_throwsSecurityException() {
        Uri fileUri = mBaseUri.buildUpon().appendPath("0").appendPath("test.txt").build();
        assertThrows(SecurityException.class, () -> mProvider.openFile(fileUri, "w"));
        assertThrows(SecurityException.class, () -> mProvider.openFile(fileUri, "rw"));
        assertThrows(SecurityException.class, () -> mProvider.openFile(fileUri, "wa"));
    }

    @Test
    public void testOpenFile_pathTraversal_throwsSecurityException() {
        // Construct a URI with an encoded path traversal segment
        Uri traversalUri =
                mBaseUri.buildUpon()
                        .appendPath("0")
                        .appendEncodedPath("..%2F..%2Fetc%2Fpasswd")
                        .build();
        assertThrows(SecurityException.class, () -> mProvider.openFile(traversalUri, "r"));
    }

    @Test
    public void testOpenFile_invalidScheme_throwsFileNotFoundException() {
        Uri invalidSchemeUri =
                mBaseUri.buildUpon().scheme("file").appendPath("0").appendPath("test.txt").build();
        assertThrows(FileNotFoundException.class, () -> mProvider.openFile(invalidSchemeUri, "r"));
    }

    @Test
    public void testOpenFile_subfolder_throwsFileNotFoundException() {
        Uri subfolderUri =
                mBaseUri.buildUpon()
                        .appendPath("0")
                        .appendPath("subfolder")
                        .appendPath("test.txt")
                        .build();
        assertThrows(FileNotFoundException.class, () -> mProvider.openFile(subfolderUri, "r"));
    }

    @Test
    public void testOpenFile_validFile_throwsFileNotFoundException() {
        Uri fileUri = mBaseUri.buildUpon().appendPath("0").appendPath("valid_file.txt").build();
        assertThrows(FileNotFoundException.class, () -> mProvider.openFile(fileUri, "r"));
    }

    @Test
    public void testDelete_returnsZero() {
        assertEquals(0, mProvider.delete(mBaseUri, null, null));
    }

    @Test
    public void testUpdate_returnsZero() {
        assertEquals(0, mProvider.update(mBaseUri, null, null, null));
    }

    @Test
    public void testInsert_returnsNull() {
        assertNull(mProvider.insert(mBaseUri, null));
    }

    @Test
    public void testQuery_returnsNull() {
        assertNull(mProvider.query(mBaseUri, null, null, null, null));
    }

    @Test
    public void testGetType_resolvesCorrectly() {
        Uri txtUri = mBaseUri.buildUpon().appendPath("0").appendPath("document.txt").build();
        assertEquals("text/plain", mProvider.getType(txtUri));

        Uri jpgUri = mBaseUri.buildUpon().appendPath("0").appendPath("image.jpg").build();
        assertEquals("image/jpeg", mProvider.getType(jpgUri));

        Uri unknownUri = mBaseUri.buildUpon().appendPath("0").appendPath("unknown_file").build();
        assertNull(mProvider.getType(unknownUri));
    }
}
