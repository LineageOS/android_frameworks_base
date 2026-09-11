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

package com.android.server.notification;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;

import androidx.annotation.Nullable;

import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

public class TestContactsHelper {
    private final Context mContext;
    private final ContentResolver mContentResolver;

    public TestContactsHelper() {
        mContext = mock(Context.class);
        mContentResolver = mock(ContentResolver.class);
        when(mContext.getContentResolver()).thenReturn(mContentResolver);

    }

    public void setupQueryBehavior(Uri lookupUri, int id, String lookupKey, boolean starred,
            boolean hasPhone, @Nullable String color, @Nullable Integer colorFlags) {
        Cursor cursor = makeMockCursor(id, lookupKey, starred, hasPhone, color, colorFlags);
        when(mContentResolver.query(eq(lookupUri), any(), any(), any(), any()))
                .thenReturn(cursor);
    }

    public Context getContext() {
        return mContext;
    }

    private Cursor makeMockCursor(int id, String lookupKey, boolean starred, boolean hasPhone,
            @Nullable String color, @Nullable Integer colorFlags) {
        Cursor mockCursor = mock(Cursor.class);
        when(mockCursor.moveToFirst()).thenReturn(true);
        doAnswer(new Answer<Boolean>() {
            boolean mAccessed = false;
            @Override
            public Boolean answer(InvocationOnMock invocation) throws Throwable {
                if (!mAccessed) {
                    mAccessed = true;
                    return true;
                }
                return false;
            }

        }).when(mockCursor).moveToNext();

        // id
        when(mockCursor.getColumnIndex(ContactsContract.Contacts._ID)).thenReturn(0);
        when(mockCursor.getInt(0)).thenReturn(id);

        // lookup key
        when(mockCursor.getColumnIndex(ContactsContract.Contacts.LOOKUP_KEY)).thenReturn(1);
        when(mockCursor.getString(1)).thenReturn(lookupKey);

        // starred
        when(mockCursor.getColumnIndex(ContactsContract.Contacts.STARRED)).thenReturn(2);
        when(mockCursor.getInt(2)).thenReturn(starred ? 1 : 0);

        // has phone number
        when(mockCursor.getColumnIndex(ContactsContract.Contacts.HAS_PHONE_NUMBER)).thenReturn(3);
        when(mockCursor.getInt(3)).thenReturn(hasPhone ? 1 : 0);

        when(mockCursor.getColumnIndex(ContactsContract.Contacts.COLOR)).thenReturn(-1);
        if (android.app.Flags.enableIncomingCallLightColors()) {
            when(mockCursor.getColumnIndex(ContactsContract.Contacts.COLOR)).thenReturn(4);
            when(mockCursor.getString(4)).thenReturn(color);
        }

        when(mockCursor.getColumnIndex(ContactsContract.Contacts.COLOR_FLAGS)).thenReturn(-1);
        if (android.app.Flags.messagingLights()) {
            when(mockCursor.getColumnIndex(ContactsContract.Contacts.COLOR_FLAGS)).thenReturn(5);
            if (colorFlags != null) {
                when(mockCursor.isNull(5)).thenReturn(false);
                when(mockCursor.getInt(5)).thenReturn(colorFlags);
            } else {
                when(mockCursor.isNull(5)).thenReturn(true);
            }
        }

        return mockCursor;
    }
}
