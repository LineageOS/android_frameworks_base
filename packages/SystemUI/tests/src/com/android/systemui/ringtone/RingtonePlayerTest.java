/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.ringtone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.IBinder;
import android.os.UserHandle;
import android.platform.test.annotations.EnableFlags;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.systemui.SysuiTestCase;
import com.android.systemui.media.RingtonePlayer;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class RingtonePlayerTest extends SysuiTestCase {

    private RingtonePlayer mRingtonePlayer;
    private Object mCallback;

    @Mock
    private Context mMockContext;

    @Before
    public void setup() throws Exception {
        MockitoAnnotations.initMocks(this);
        mRingtonePlayer = new RingtonePlayer(mMockContext);

        // access private mCallback via reflection
        Field field = RingtonePlayer.class.getDeclaredField("mCallback");
        field.setAccessible(true);
        mCallback = field.get(mRingtonePlayer);

        // default to denying URI permission check
        when(mMockContext.checkUriPermission(
                any(Uri.class), anyInt(), anyInt(), anyInt()))
                .thenReturn(PackageManager.PERMISSION_DENIED);
    }

    private void callEnforceUriUserIdInternal(Uri uri, int uid, int pid, int callerUserId)
            throws Exception {
        Method enforceMethod = mCallback.getClass().getDeclaredMethod(
                "enforceUriUserIdInternal", Uri.class, IBinder.class, int.class,
                int.class, int.class);
        enforceMethod.setAccessible(true);
        try {
            enforceMethod.invoke(mCallback, uri, null, uid, pid, callerUserId);
        } catch (InvocationTargetException e) {
            if (e.getTargetException() instanceof SecurityException) {
                throw (SecurityException) e.getTargetException();
            }
            throw (Exception) e.getTargetException();
        }
    }

    @Test
    @EnableFlags(android.media.audio.Flags.FLAG_RINGTONE_USER_URI_CHECK)
    public void testEnforceUriUserId_differentUser_throwsException() throws Exception {
        int callerUserId = 0;
        int otherUserId = callerUserId + 10;
        int uid = UserHandle.getUid(callerUserId, 10000); // Application UID
        int pid = 1234;

        Uri uri = Uri.parse("content://" + otherUserId + "@media/external/audio/media/1");

        // expect a SecurityException due to the UserId mismatch
        assertThrows(SecurityException.class, () -> {
            callEnforceUriUserIdInternal(uri, uid, pid, callerUserId);
        });
    }

    @Test
    @EnableFlags(android.media.audio.Flags.FLAG_RINGTONE_USER_URI_CHECK)
    public void testEnforceUriUserId_matchingUser_noSecurityException() throws Exception {
        int callerUserId = 10;
        int uid = UserHandle.getUid(callerUserId, 10000); // Application UID
        int pid = 1234;

        Uri uri = Uri.parse("content://" + callerUserId + "@media/external/audio/media/1");

        // should not throw any exception
        callEnforceUriUserIdInternal(uri, uid, pid, callerUserId);
    }

    @Test
    @EnableFlags(android.media.audio.Flags.FLAG_RINGTONE_USER_URI_CHECK)
    public void testEnforceUriUserId_userCurrentAlias_resolved() throws Exception {
        int currentUser = ActivityManager.getCurrentUser();
        int callerUserId = currentUser + 10;
        int uid = UserHandle.getUid(callerUserId, 10000); // Application UID
        int pid = 1234;

        // URI with USER_CURRENT alias (-2)
        Uri uri = Uri.parse("content://-2@media/external/audio/media/1");

        // expect SecurityException because the resolved uriUserId (currentUser) != callerUserId
        assertThrows(SecurityException.class, () -> {
            callEnforceUriUserIdInternal(uri, uid, pid, callerUserId);
        });
    }

    private String callGetTitle(Uri uri) throws Exception {
        Method getTitleMethod = mCallback.getClass().getDeclaredMethod("getTitle", Uri.class);
        getTitleMethod.setAccessible(true);
        try {
            return (String) getTitleMethod.invoke(mCallback, uri);
        } catch (InvocationTargetException e) {
            if (e.getTargetException() instanceof Exception) {
                throw (Exception) e.getTargetException();
            }
            throw e;
        }
    }

    @Test
    public void testGetTitle_customUri_returnsLastPathSegment() throws Exception {
        Context mockUserContext = mock(Context.class);
        when(mMockContext.getPackageName()).thenReturn("com.android.systemui");
        when(mMockContext.createPackageContextAsUser(
                anyString(), anyInt(), any(UserHandle.class)))
                .thenReturn(mockUserContext);

        ContentResolver mockContentResolver = mock(ContentResolver.class);
        when(mockUserContext.getContentResolver()).thenReturn(mockContentResolver);

        Uri uri = Uri.parse("content://custom-authority/my_awesome_ringtone");

        String title = callGetTitle(uri);

        assertEquals("my_awesome_ringtone", title);
    }

    @Test
    public void testGetTitle_mediaStoreUri_returnsTitleFromCursor() throws Exception {
        Context mockUserContext = mock(Context.class);
        when(mMockContext.getPackageName()).thenReturn("com.android.systemui");
        when(mMockContext.createPackageContextAsUser(
                anyString(), anyInt(), any(UserHandle.class)))
                .thenReturn(mockUserContext);

        ContentResolver mockContentResolver = mock(ContentResolver.class);
        when(mockUserContext.getContentResolver()).thenReturn(mockContentResolver);

        Uri uri = Uri.parse("content://media/external/audio/media/1");

        Cursor mockCursor = mock(Cursor.class);
        when(mockCursor.getCount()).thenReturn(1);
        when(mockCursor.moveToFirst()).thenReturn(true);
        when(mockCursor.getString(1)).thenReturn("Mocked Ringtone Title");

        when(mockContentResolver.query(
                eq(uri),
                any(),
                any(),
                any(),
                any()))
                .thenReturn(mockCursor);

        String title = callGetTitle(uri);

        assertEquals("Mocked Ringtone Title", title);
        verify(mockCursor).close();
    }
}
