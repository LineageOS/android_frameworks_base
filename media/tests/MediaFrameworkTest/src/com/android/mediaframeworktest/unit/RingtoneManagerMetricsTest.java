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

package com.android.mediaframeworktest.unit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertEquals;

import android.content.ContentResolver;
import android.database.Cursor;
import java.io.FileNotFoundException;
import android.media.RingtoneManager;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.dx.mockito.inline.extended.ExtendedMockito;
import com.android.internal.util.FrameworkStatsLog;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockitoSession;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class RingtoneManagerMetricsTest {

    private MockitoSession mMockitoSession;
    private ContentResolver mMockContentResolver;

    @Before
    public void setUp() {
        mMockitoSession = ExtendedMockito.mockitoSession()
                .mockStatic(FrameworkStatsLog.class)
                .startMocking();
        mMockContentResolver = mock(ContentResolver.class);
    }

    @After
    public void tearDown() {
        mMockitoSession.finishMocking();
    }

    @Test
    public void testGetRingtoneUriForRestore_NullInput_LogsIdleNullInput() throws Exception {
        RingtoneManager.getRingtoneUriForRestore(
                mMockContentResolver, null, RingtoneManager.TYPE_RINGTONE);

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.RINGTONE_RESTORE_REPORTED),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RESULT__RESTORE_RESULT_IDLE_NULL_INPUT),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RINGTONE_TYPE__RINGTONE_TYPE_RINGTONE),
                eq(0)));
    }

    @Test
    public void testGetRingtoneUriForRestore_UncanonicalizeSuccess_LogsSuccess() throws Exception {
        String uriString = "content://media/external/audio/media/10";
        Uri canonicalUri = Uri.parse(uriString);
        Uri uncanonicalizedUri = Uri.parse("content://media/external/audio/media/20");
        Uri finalUri = Uri.parse("content://media/external/audio/media/20?canonical=1");

        when(mMockContentResolver.uncanonicalize(canonicalUri)).thenReturn(uncanonicalizedUri);
        when(mMockContentResolver.canonicalize(uncanonicalizedUri)).thenReturn(finalUri);

        RingtoneManager.getRingtoneUriForRestore(
                mMockContentResolver, uriString, RingtoneManager.TYPE_ALARM);

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.RINGTONE_RESTORE_REPORTED),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RESULT__RESTORE_RESULT_SUCCESS_UNCANONICALIZE),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RINGTONE_TYPE__RINGTONE_TYPE_ALARM),
                eq(0)));
    }

    @Test
    public void testGetRingtoneUriForRestore_InvalidType_LogsUnknown() throws Exception {
        String uriString = "content://media/external/audio/media/10";
        Uri canonicalUri = Uri.parse(uriString);

        when(mMockContentResolver.uncanonicalize(canonicalUri)).thenReturn(null);

        assertThrows(IllegalArgumentException.class, () -> {
            RingtoneManager.getRingtoneUriForRestore(
                    mMockContentResolver, uriString, -1);
        });

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.RINGTONE_RESTORE_REPORTED),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RESULT__RESTORE_RESULT_UNKNOWN),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RINGTONE_TYPE__RINGTONE_TYPE_UNKNOWN),
                eq(0)));
    }

    @Test
    public void testGetRingtoneUriForRestore_NullCursor_LogsFailQueryNoItem() throws Exception {
        String uriString = "content://media/external/audio/media/10?title=test";
        Uri canonicalUri = Uri.parse(uriString);

        when(mMockContentResolver.uncanonicalize(canonicalUri)).thenReturn(null);
        when(mMockContentResolver.query(any(), any(), any(), any(), any(), any()))
                .thenReturn(null);

        assertThrows(FileNotFoundException.class, () -> {
            RingtoneManager.getRingtoneUriForRestore(
                    mMockContentResolver, uriString, RingtoneManager.TYPE_RINGTONE);
        });

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.RINGTONE_RESTORE_REPORTED),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RESULT__RESTORE_RESULT_FAIL_QUERY_NO_ITEM),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RINGTONE_TYPE__RINGTONE_TYPE_RINGTONE),
                eq(0)));
    }

    @Test
    public void testGetRingtoneUriForRestore_EmptyCursor_LogsFailQueryNoItem() throws Exception {
        String uriString = "content://media/external/audio/media/10?title=test";
        Uri canonicalUri = Uri.parse(uriString);
        Cursor mockCursor = mock(Cursor.class);

        when(mMockContentResolver.uncanonicalize(canonicalUri)).thenReturn(null);
        when(mMockContentResolver.query(any(), any(), any(), any(), any(), any()))
                .thenReturn(mockCursor);
        when(mockCursor.getCount()).thenReturn(0);

        assertThrows(FileNotFoundException.class, () -> {
            RingtoneManager.getRingtoneUriForRestore(
                    mMockContentResolver, uriString, RingtoneManager.TYPE_RINGTONE);
        });

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.RINGTONE_RESTORE_REPORTED),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RESULT__RESTORE_RESULT_FAIL_QUERY_NO_ITEM),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RINGTONE_TYPE__RINGTONE_TYPE_RINGTONE),
                eq(0)));
    }

    @Test
    public void testGetRingtoneUriForRestore_MultipleItems_LogsFailQueryMultiple()
            throws Exception {
        String uriString = "content://media/external/audio/media/10?title=test";
        Uri canonicalUri = Uri.parse(uriString);
        Cursor mockCursor = mock(Cursor.class);

        when(mMockContentResolver.uncanonicalize(canonicalUri)).thenReturn(null);
        when(mMockContentResolver.query(any(), any(), any(), any(), any(), any()))
                .thenReturn(mockCursor);
        when(mockCursor.getCount()).thenReturn(2);

        assertThrows(FileNotFoundException.class, () -> {
            RingtoneManager.getRingtoneUriForRestore(
                    mMockContentResolver, uriString, RingtoneManager.TYPE_RINGTONE);
        });

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.RINGTONE_RESTORE_REPORTED),
                eq(FrameworkStatsLog
                    .RINGTONE_RESTORE_REPORTED__RESULT__RESTORE_RESULT_FAIL_QUERY_MULTIPLE_ITEMS),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RINGTONE_TYPE__RINGTONE_TYPE_RINGTONE),
                eq(2)));
    }

    @Test
    public void testGetRingtoneUriForRestore_MoveToFirstFails_LogsFailQueryNoItem()
            throws Exception {
        String uriString = "content://media/external/audio/media/10?title=test";
        Uri canonicalUri = Uri.parse(uriString);
        Cursor mockCursor = mock(Cursor.class);

        when(mMockContentResolver.uncanonicalize(canonicalUri)).thenReturn(null);
        when(mMockContentResolver.query(any(), any(), any(), any(), any(), any()))
                .thenReturn(mockCursor);
        when(mockCursor.getCount()).thenReturn(1);
        when(mockCursor.moveToFirst()).thenReturn(false);

        assertThrows(FileNotFoundException.class, () -> {
            RingtoneManager.getRingtoneUriForRestore(
                    mMockContentResolver, uriString, RingtoneManager.TYPE_RINGTONE);
        });

        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.RINGTONE_RESTORE_REPORTED),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RESULT__RESTORE_RESULT_FAIL_QUERY_NO_ITEM),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RINGTONE_TYPE__RINGTONE_TYPE_RINGTONE),
                eq(0)));
    }

    @Test
    public void testGetRingtoneUriForRestore_CanonicalizeFails_LogsFailCanonicalize()
            throws Exception {
        String uriString = "content://media/external/audio/media/10?title=test";
        Uri canonicalUri = Uri.parse(uriString);
        Cursor mockCursor = mock(Cursor.class);
        Uri queryResultUri = Uri.parse("content://media/external/audio/media/10");

        when(mMockContentResolver.uncanonicalize(canonicalUri)).thenReturn(null);
        when(mMockContentResolver.query(any(), any(), any(), any(), any(), any()))
                .thenReturn(mockCursor);
        when(mockCursor.getCount()).thenReturn(1);
        when(mockCursor.moveToFirst()).thenReturn(true);
        when(mockCursor.getLong(0)).thenReturn(10L);
        when(mMockContentResolver.canonicalize(queryResultUri)).thenReturn(null);

        Uri result = RingtoneManager.getRingtoneUriForRestore(
                mMockContentResolver, uriString, RingtoneManager.TYPE_RINGTONE);

        assertNull(result);
        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.RINGTONE_RESTORE_REPORTED),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RESULT__RESTORE_RESULT_FAIL_CANONICALIZE),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RINGTONE_TYPE__RINGTONE_TYPE_RINGTONE),
                eq(0)));
    }

    @Test
    public void testGetRingtoneUriForRestore_QuerySuccess_LogsSuccessQuery()
            throws Exception {
        String uriString = "content://media/external/audio/media/10?title=test";
        Uri canonicalUri = Uri.parse(uriString);
        Cursor mockCursor = mock(Cursor.class);
        Uri queryResultUri = Uri.parse("content://media/external/audio/media/10");
        Uri finalUri = Uri.parse("content://media/external/audio/media/10?canonical=1");

        when(mMockContentResolver.uncanonicalize(canonicalUri)).thenReturn(null);
        when(mMockContentResolver.query(any(), any(), any(), any(), any(), any()))
                .thenReturn(mockCursor);
        when(mockCursor.getCount()).thenReturn(1);
        when(mockCursor.moveToFirst()).thenReturn(true);
        when(mockCursor.getLong(0)).thenReturn(10L);
        when(mMockContentResolver.canonicalize(queryResultUri)).thenReturn(finalUri);

        Uri result = RingtoneManager.getRingtoneUriForRestore(
                mMockContentResolver, uriString, RingtoneManager.TYPE_RINGTONE);

        assertEquals(finalUri, result);
        ExtendedMockito.verify(() -> FrameworkStatsLog.write(
                eq(FrameworkStatsLog.RINGTONE_RESTORE_REPORTED),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RESULT__RESTORE_RESULT_SUCCESS_QUERY),
                eq(FrameworkStatsLog
                        .RINGTONE_RESTORE_REPORTED__RINGTONE_TYPE__RINGTONE_TYPE_RINGTONE),
                eq(0)));
    }
}
