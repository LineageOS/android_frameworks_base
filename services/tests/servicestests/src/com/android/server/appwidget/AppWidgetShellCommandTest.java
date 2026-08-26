/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.server.appwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import static java.io.FileDescriptor.err;
import static java.io.FileDescriptor.in;
import static java.io.FileDescriptor.out;

import android.app.ActivityManager;
import android.os.Binder;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.UserHandle;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

/**
 * Test class for {@link AppWidgetShellCommand}.
 *
 * Build/Install/Run:
 *  atest FrameworksServicesTests:com.android.server.appwidget.AppWidgetShellCommandTest
 */
@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class AppWidgetShellCommandTest {

    @Mock
    private AppWidgetServiceImpl mMockAppWidgetService;

    private AppWidgetShellCommand mCommand;
    private final Binder mBinder = new Binder();
    private final ShellCallback mShellCallback = new ShellCallback();
    private final ResultReceiver mResultReceiver =
            new ResultReceiver(new Handler(Looper.getMainLooper()));

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mCommand = new AppWidgetShellCommand(mMockAppWidgetService);
    }

    private int exec(String[] args) {
        mCommand.init(mBinder, in, out, err, args, 0);
        return mCommand.exec(mBinder, in, out, err, args, mShellCallback, mResultReceiver);
    }

    @Test
    public void testGrantBind_defaultUser() {
        int result = exec(new String[]{"grantbind", "--package", "com.example.app"});

        assertEquals(0, result);
        verify(mMockAppWidgetService).setBindAppWidgetPermission(
                eq("com.example.app"), eq(UserHandle.USER_SYSTEM), eq(true));
    }

    @Test
    public void testGrantBind_specificUser() {
        int result = exec(new String[]{
                "grantbind", "--package", "com.example.app", "--user", "10"});

        assertEquals(0, result);
        verify(mMockAppWidgetService).setBindAppWidgetPermission(
                eq("com.example.app"), eq(10), eq(true));
    }

    @Test
    public void testGrantBind_currentUser() {
        int result = exec(new String[]{
                "grantbind", "--package", "com.example.app", "--user", "current"});

        assertEquals(0, result);
        verify(mMockAppWidgetService).setBindAppWidgetPermission(
                eq("com.example.app"), eq(ActivityManager.getCurrentUser()), eq(true));
    }

    @Test
    public void testRevokeBind_defaultUser() {
        int result = exec(new String[]{"revokebind", "--package", "com.example.app"});

        assertEquals(0, result);
        verify(mMockAppWidgetService).setBindAppWidgetPermission(
                eq("com.example.app"), eq(UserHandle.USER_SYSTEM), eq(false));
    }

    @Test
    public void testRevokeBind_specificUser() {
        int result = exec(new String[]{
                "revokebind", "--package", "com.example.app", "--user", "10"});

        assertEquals(0, result);
        verify(mMockAppWidgetService).setBindAppWidgetPermission(
                eq("com.example.app"), eq(10), eq(false));
    }

    @Test
    public void testMissingPackage() {
        int result = exec(new String[]{"grantbind"});

        assertNotEquals(0, result);
        verify(mMockAppWidgetService, never()).setBindAppWidgetPermission(
                anyString(), anyInt(), anyBoolean());
    }

    @Test
    public void testUnknownOption() {
        int result = exec(new String[]{"grantbind", "--unknown"});

        assertNotEquals(0, result);
        verify(mMockAppWidgetService, never()).setBindAppWidgetPermission(
                anyString(), anyInt(), anyBoolean());
    }

    @Test
    public void testInvalidUser() {
        int result = exec(new String[]{
                "grantbind", "--package", "com.example.app", "--user", "invalid"});

        assertNotEquals(0, result);
        verify(mMockAppWidgetService, never()).setBindAppWidgetPermission(
                anyString(), anyInt(), anyBoolean());
    }

    @Test
    public void testHelp() {
        int result = exec(new String[]{"help"});

        assertEquals(-1, result);
    }
}
