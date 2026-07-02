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

package com.android.server.people.prediction.core;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.database.MatrixCursor;
import android.net.Uri;
import android.provider.ContactsContract;
import android.test.mock.MockContentProvider;
import android.test.mock.MockContentResolver;

import com.android.server.people.prediction.utils.Cursor;

import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class RequestContextTest {
    private TestContentProvider contentProvider;
    private MockContentResolver mockContentResolver;
    private Context mockContext;

    @Before
    public void setUp() {
        contentProvider = new TestContentProvider();
        mockContentResolver = new MockContentResolver();
        mockContentResolver.addProvider(ContactsContract.AUTHORITY, contentProvider);
        mockContext = mock(Context.class);
        when(mockContext.getContentResolver()).thenReturn(mockContentResolver);
    }

    @Test
    public void testqueryAsCallingUser() {
        MatrixCursor cursor = new MatrixCursor(new String[] {"int_col"});
        cursor.addRow(new Object[] {1});
        contentProvider.registerCursor(ContactsContract.Contacts.CONTENT_URI, cursor);

        RequestContext requestContext =
                new RequestContext(mockContext, mockContext, Instant.now(), Collections.emptySet());
        Cursor result =
                requestContext.queryAsCallingUser(
                        ContactsContract.Contacts.CONTENT_URI,
                        new String[] {"int_col"},
                        /* selection= */ null,
                        /* selectionArgs= */ null,
                        /* sortOrder= */ null);

        result.moveToFirst();
        assertThat(result.isNull("int_col")).isFalse();
        assertThat(result.getIntOrNull("int_col")).isEqualTo(1);
        assertThat(result.isNull("non_existent_col")).isTrue();
    }

    @Test
    public void testqueryAsCallingUser_nullCursor() {
        contentProvider.registerCursor(ContactsContract.Contacts.CONTENT_URI, null);

        RequestContext requestContext =
                new RequestContext(mockContext, mockContext, Instant.now(), Collections.emptySet());
        Cursor result =
                requestContext.queryAsCallingUser(
                        ContactsContract.Contacts.CONTENT_URI,
                        new String[] {"int_col"},
                        /* selection= */ null,
                        /* selectionArgs= */ null,
                        /* sortOrder= */ null);

        assertThat(result).isNull();
    }

    private static final class TestContentProvider extends MockContentProvider {
        private Map<Uri, android.database.Cursor> mUriToCursorMap = new HashMap<>();

        @Override
        public android.database.Cursor query(
                Uri uri,
                String[] projection,
                String selection,
                String[] selectionArgs,
                String sortOrder) {
            return mUriToCursorMap.get(uri);
        }

        void registerCursor(Uri uri, android.database.Cursor cursor) {
            mUriToCursorMap.put(uri, cursor);
        }
    }
}
