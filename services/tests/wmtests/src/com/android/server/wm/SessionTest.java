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

package com.android.server.wm;

import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION;

import static com.android.server.wm.testing.Assert.assertThrows;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import android.content.ClipData;
import android.os.Binder;
import android.os.IBinder;
import android.view.SurfaceControl;
import android.view.WindowInputChannelParams;
import android.view.inputmethod.ImeTracker;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for the {@link Session} class.
 *
 * Build/Install/Run:
 * atest WmTests:SessionTest
 */
@RunWith(WindowTestRunner.class)
public final class SessionTest extends WindowTestsBase {

    @Test
    public void testPerformDrag_VisibleBackgroundUser_Blocked() {
        // 1. Create a visible background user.
        final int visibleBackgroundUserId = 11;
        doReturn(true).when(mWm.mUmInternal).isVisibleBackgroundFullUser(visibleBackgroundUserId);

        // 2. Create a secondary display and attach it to the visible background user.
        final DisplayContent dc = createNewDisplay();
        final int displayId = dc.getDisplayId();

        final WindowState win = newWindowBuilder("WindowOnSecondaryDisplay",
                TYPE_APPLICATION).setDisplay(dc).build();

        doReturn(visibleBackgroundUserId).when(mWm.mUmInternal).getUserAssignedToDisplay(displayId);

        // 4. Create the Session instance and call performDrag
        final Session session = createTestSession(mWm.mAtmService);
        final IBinder token = session.performDrag(
                win.mClient,
                /* flags= */ 0,
                mock(SurfaceControl.class),
                /* touchSource= */ 0,
                /* touchDeviceId= */ 0,
                /* touchPointerId= */ 0,
                /* metaState */ 0,
                /* touchX= */ 0,
                /* touchY= */ 0,
                /* thumbCenterX= */ 0,
                /* thumbCenterY= */ 0,
                mock(ClipData.class)
        );

        // Verify Drag-n-Drop is blocked for visible background user
        assertNull("PerformDrag must be blocked for visible background users on secondary displays",
                token);
    }

    @Test
    public void testSanitizeInputChannelParams_NoPermission() {
        doReturn(android.content.pm.PackageManager.PERMISSION_DENIED)
                .when(mWm.mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.START_TASKS_FROM_RECENTS);

        final Session session = createTestSession(mWm.mAtmService);
        final WindowInputChannelParams params = new WindowInputChannelParams();
        final Task task = createTask(mDefaultDisplay);
        params.attachedToToken = task.getOrCreateRemoteToken().toWindowContainerToken();

        assertThrows(SecurityException.class, () -> {
            session.sanitizeInputChannelParams(params);
        });
    }

    @Test
    public void testSanitizeInputChannelParams_ContainerNotFound() {
        doReturn(android.content.pm.PackageManager.PERMISSION_GRANTED)
                .when(mWm.mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.START_TASKS_FROM_RECENTS);

        final Session session = createTestSession(mWm.mAtmService);
        final WindowInputChannelParams params = new WindowInputChannelParams();
        params.attachedToToken =  new WindowContainer.RemoteToken(null).toWindowContainerToken();

        assertThrows(SecurityException.class, () -> {
            session.sanitizeInputChannelParams(params);
        });
    }

    @Test
    public void testSanitizeInputChannelParams_WindowTokenOverridesAttachedToToken() {
        doReturn(android.content.pm.PackageManager.PERMISSION_GRANTED)
                .when(mWm.mContext)
                .checkCallingOrSelfPermission(android.Manifest.permission.START_TASKS_FROM_RECENTS);

        final Session session = createTestSession(mWm.mAtmService);
        final WindowInputChannelParams params = new WindowInputChannelParams();

        final Task task = createTask(mDefaultDisplay);
        params.attachedToToken = task.getOrCreateRemoteToken().toWindowContainerToken();
        params.windowToken = new Binder();

        session.sanitizeInputChannelParams(params);

        assertNull(params.attachedToToken);
    }

    @Test
    @SetupWindows(addWindows = W_INPUT_METHOD)
    public void testNotifyImeWindowVisibilityChangedFromClient_ValidImeWindow() {
        final Session session = mImeWindow.mSession;
        mWm.mWindowMap.put(mImeWindow.mClient.asBinder(), mImeWindow);

        final ImeTracker.Token token = ImeTracker.Token.empty();
        session.notifyImeWindowVisibilityChangedFromClient(mImeWindow.mClient, /* visible= */ true,
                token);

        final ImeInsetsSourceProvider imeSourceProvider = mDisplayContent
                .getInsetsStateController().getImeSourceProvider();
        assertEquals(token, imeSourceProvider.getAndClearStatsToken());
    }

    @Test
    public void testNotifyImeWindowVisibilityChangedFromClient_InvalidImeWindow() {
        final WindowState win = newWindowBuilder("nonImeWindow", TYPE_APPLICATION)
                .setClientWindow(new TestIWindow())
                .build();
        final Session session = win.mSession;
        mWm.mWindowMap.put(win.mClient.asBinder(), win);

        final ImeTracker.Token token = ImeTracker.Token.empty();
        session.notifyImeWindowVisibilityChangedFromClient(win.mClient, /* visible= */ true, token);

        final ImeInsetsSourceProvider imeSourceProvider = mDisplayContent
                .getInsetsStateController().getImeSourceProvider();
        assertNull(imeSourceProvider.getAndClearStatsToken());
    }
}
