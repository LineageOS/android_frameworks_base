/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.people.prediction.utils;

import static com.google.common.truth.Truth.assertThat;

import android.database.MatrixCursor;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class CursorTest {

    private Cursor mCursor;

    @Before
    public void setUp() {
        MatrixCursor cursor = new MatrixCursor(new String[] {"int_col", "long_col", "string_col"});
        cursor.addRow(new Object[] {1, 2L, "test"});
        cursor.addRow(new Object[] {null, null, null});
        mCursor = new Cursor(cursor);
    }

    @Test
    public void testIsNull() {
        mCursor.moveToFirst();
        assertThat(mCursor.isNull(/* columnIndex= */ -1)).isTrue();
        assertThat(mCursor.isNull("int_col")).isFalse();
        // Column doesn't exist
        assertThat(mCursor.isNull("non_existent_col")).isTrue();

        mCursor.moveToNext();
        assertThat(mCursor.isNull("int_col")).isTrue();
    }

    @Test
    public void testGetIntOrNull() {
        mCursor.moveToFirst();
        assertThat(mCursor.getIntOrNull(/* columnIndex= */ -1)).isNull();
        assertThat(mCursor.getIntOrNull("int_col")).isEqualTo(1);
        assertThat(mCursor.getIntOrNull("non_existent_col")).isNull();

        mCursor.moveToNext();
        assertThat(mCursor.getIntOrNull("int_col")).isNull();
    }

    @Test
    public void testGetLongOrNull() {
        mCursor.moveToFirst();
        assertThat(mCursor.getLongOrNull(/* columnIndex= */ -1)).isNull();
        assertThat(mCursor.getLongOrNull("long_col")).isEqualTo(2L);
        assertThat(mCursor.getLongOrNull("non_existent_col")).isNull();

        mCursor.moveToNext();
        assertThat(mCursor.getLongOrNull("long_col")).isNull();
    }

    @Test
    public void testGetStringOrNull() {
        mCursor.moveToFirst();
        assertThat(mCursor.getStringOrNull(/* columnIndex= */ -1)).isNull();
        assertThat(mCursor.getStringOrNull("string_col")).isEqualTo("test");
        assertThat(mCursor.getStringOrNull("non_existent_col")).isNull();

        mCursor.moveToNext();
        assertThat(mCursor.getStringOrNull("string_col")).isNull();
    }
}
