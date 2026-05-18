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

import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.mock;

import android.os.IBinder;
import android.window.InputTransferToken;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;

/**
 * Tests for the {@link EmbeddedWindowController} class.
 *
 * Build/Install/Run:
 * atest WmTests:EmbeddedWindowControllerTest
 */
@RunWith(WindowTestRunner.class)
public final class EmbeddedWindowControllerTest extends WindowTestsBase {
    @Test
    public void testWindowContainerRemoved_clearsAttachedToWindowContainer() {
        final Task task = createTask(mDefaultDisplay);
        final ActivityRecord activity = createActivityRecord(mDefaultDisplay);
        final IBinder clientToken = mock(IBinder.class);
        final EmbeddedWindowController.EmbeddedWindow embeddedWindow =
                new EmbeddedWindowController.EmbeddedWindow(mock(Session.class), mWm, clientToken,
                        null /* hostWindow */, 0 /* callingUid */, 0 /* callingPid */,
                        "" /* callingPackage */, TYPE_APPLICATION_OVERLAY,
                        mDefaultDisplay.mDisplayId, mock(InputTransferToken.class),
                        "inputHandleName", true /* isFocusable */);
        embeddedWindow.setAttachedToWindowContainer(
                task.getOrCreateRemoteToken().toWindowContainerToken());
        assertEquals(task, embeddedWindow.getAttachedToTask());

        mWm.mEmbeddedWindowController.add(clientToken, embeddedWindow);

        activity.removeImmediately();
        assertEquals(embeddedWindow.getAttachedToTask(), task);

        task.removeImmediately();
        assertNull(embeddedWindow.getAttachedToTask());
    }

    @Test
    public void testGetAttachedWindows() {
        final Task task = createTask(mDefaultDisplay);
        final IBinder clientToken = mock(IBinder.class);
        final EmbeddedWindowController.EmbeddedWindow embeddedWindow =
                new EmbeddedWindowController.EmbeddedWindow(mock(Session.class), mWm, clientToken,
                        null /* hostWindow */, 0 /* callingUid */, 0 /* callingPid */,
                        "" /* callingPackage */, TYPE_APPLICATION_OVERLAY,
                        mDefaultDisplay.mDisplayId, mock(InputTransferToken.class),
                        "inputHandleName", true /* isFocusable */);
        embeddedWindow.setAttachedToWindowContainer(
                task.getOrCreateRemoteToken().toWindowContainerToken());

        mWm.mEmbeddedWindowController.add(clientToken, embeddedWindow);

        List<EmbeddedWindowController.EmbeddedWindow> attachedWindows =
                mWm.mEmbeddedWindowController.getAttachedWindows(task);
        assertEquals(1, attachedWindows.size());
        assertEquals(embeddedWindow, attachedWindows.get(0));
    }
}
