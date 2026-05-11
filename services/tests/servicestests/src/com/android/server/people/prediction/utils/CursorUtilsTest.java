/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file
 * except in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.people.prediction.utils;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.database.Cursor;
import android.database.MatrixCursor;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class CursorUtilsTest {

    private MatrixCursor mCursor;

    @Before
    public void setUp() {
        mCursor = new MatrixCursor(new String[]{"int_col", "long_col", "string_col"});
        mCursor.addRow(new Object[]{1, 2L, "test"});
        mCursor.addRow(new Object[]{null, null, null});
    }


    @Test
    public void testIsNull() {
        mCursor.moveToFirst();
        assertFalse(CursorUtils.isNull(mCursor, "int_col"));

        mCursor.moveToNext();
        assertTrue(CursorUtils.isNull(mCursor, "int_col"));

        // Column doesn't exist
        assertTrue(CursorUtils.isNull(mCursor, "non_existent_col"));
    }

    @Test
    public void testGetIntOrNull() {
        mCursor.moveToFirst();
        assertThat(CursorUtils.getIntOrNull(mCursor, "int_col")).isEqualTo(1);

        mCursor.moveToNext();
        assertThat(CursorUtils.getIntOrNull(mCursor, "int_col")).isEqualTo(0);

        assertThat(CursorUtils.getIntOrNull(mCursor, "non_existent_col")).isNull();
    }

    @Test
    public void testGetLongOrNull() {
        mCursor.moveToFirst();
        assertThat(CursorUtils.getLongOrNull(mCursor, "long_col")).isEqualTo(2L);

        mCursor.moveToNext();
        assertThat(CursorUtils.getLongOrNull(mCursor, "long_col")).isEqualTo(0L);

        assertThat(CursorUtils.getLongOrNull(mCursor, "non_existent_col")).isNull();
    }

    @Test
    public void testGetStringOrNull() {
        mCursor.moveToFirst();
        assertThat(CursorUtils.getStringOrNull(mCursor, "string_col")).isEqualTo("test");

        mCursor.moveToNext();
        assertThat(CursorUtils.getStringOrNull(mCursor, "string_col")).isNull();

        assertThat(CursorUtils.getStringOrNull(mCursor, "non_existent_col")).isNull();
    }
}
