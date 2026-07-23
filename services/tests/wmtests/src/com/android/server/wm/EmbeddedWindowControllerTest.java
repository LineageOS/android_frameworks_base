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

import static android.view.WindowManager.LayoutParams.INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
import static android.view.flags.Flags.FLAG_ENABLE_GLOBAL_KEYBOARD_WINDOW_NAVIGATION;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import android.os.IBinder;
import android.platform.test.annotations.EnableFlags;
import android.window.InputTransferToken;

import com.android.window.flags.Flags;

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

    @Test
    public void testReceiveFocusFromTapOutside_isFocusable_returnsTrue() {
        mSetFlagsRule.disableFlags(FLAG_ENABLE_GLOBAL_KEYBOARD_WINDOW_NAVIGATION);
        final IBinder clientToken = mock(IBinder.class);
        final EmbeddedWindowController.EmbeddedWindow embeddedWindow =
                new EmbeddedWindowController.EmbeddedWindow(mock(Session.class), mWm, clientToken,
                        null /* hostWindow */, 0 /* callingUid */, 0 /* callingPid */,
                        "" /* callingPackage */, TYPE_APPLICATION_OVERLAY,
                        mDefaultDisplay.mDisplayId, mock(InputTransferToken.class),
                        "inputHandleName", true /* isFocusable */);

        assertTrue(embeddedWindow.receiveFocusFromTapOutside());
    }

    @Test
    public void testReceiveFocusFromTapOutside_notFocusable_returnsFalse() {
        mSetFlagsRule.disableFlags(FLAG_ENABLE_GLOBAL_KEYBOARD_WINDOW_NAVIGATION);
        final IBinder clientToken = mock(IBinder.class);
        final EmbeddedWindowController.EmbeddedWindow embeddedWindow =
                new EmbeddedWindowController.EmbeddedWindow(mock(Session.class), mWm, clientToken,
                        null /* hostWindow */, 0 /* callingUid */, 0 /* callingPid */,
                        "" /* callingPackage */, TYPE_APPLICATION_OVERLAY,
                        mDefaultDisplay.mDisplayId, mock(InputTransferToken.class),
                        "inputHandleName", false /* isFocusable */);

        assertFalse(embeddedWindow.receiveFocusFromTapOutside());
    }

    @Test
    public void testReceiveFocusFromTapOutside_hasSkipFocusOnTouchFeature_returnsFalse() {
        mSetFlagsRule.enableFlags(FLAG_ENABLE_GLOBAL_KEYBOARD_WINDOW_NAVIGATION);
        final IBinder clientToken = mock(IBinder.class);
        final EmbeddedWindowController.EmbeddedWindow embeddedWindow =
                new EmbeddedWindowController.EmbeddedWindow(mock(Session.class), mWm, clientToken,
                        null /* hostWindow */, 0 /* callingUid */, 0 /* callingPid */,
                        "" /* callingPackage */, TYPE_APPLICATION_OVERLAY,
                        mDefaultDisplay.mDisplayId, mock(InputTransferToken.class),
                        "inputHandleName", true /* isFocusable */);
        embeddedWindow.setInputFeatures(INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH);

        assertFalse(embeddedWindow.receiveFocusFromTapOutside());
    }

    @Test
    public void testReceiveFocusFromTapOutside_skipFocusFeatureButNoFlag_returnsTrue() {
        mSetFlagsRule.disableFlags(FLAG_ENABLE_GLOBAL_KEYBOARD_WINDOW_NAVIGATION);
        final IBinder clientToken = mock(IBinder.class);
        final EmbeddedWindowController.EmbeddedWindow embeddedWindow =
                new EmbeddedWindowController.EmbeddedWindow(mock(Session.class), mWm, clientToken,
                        null /* hostWindow */, 0 /* callingUid */, 0 /* callingPid */,
                        "" /* callingPackage */, TYPE_APPLICATION_OVERLAY,
                        mDefaultDisplay.mDisplayId, mock(InputTransferToken.class),
                        "inputHandleName", true /* isFocusable */);
        embeddedWindow.setInputFeatures(INPUT_FEATURE_SKIP_FOCUS_ON_TOUCH);

        assertTrue(embeddedWindow.receiveFocusFromTapOutside());
    }

    @Test
    @EnableFlags(Flags.FLAG_DELEGATE_EMBEDDED_WINDOW_FOCUS_TO_HOST)
    public void testGetTopFocusedStandaloneEmbeddedWindow() {
        final IBinder clientToken = mock(IBinder.class);
        final EmbeddedWindowController.EmbeddedWindow embeddedWindow =
                new EmbeddedWindowController.EmbeddedWindow(mock(Session.class), mWm, clientToken,
                        null /* hostWindow */, 0 /* callingUid */, 0 /* callingPid */,
                        "" /* callingPackage */, TYPE_APPLICATION_OVERLAY,
                        mDefaultDisplay.mDisplayId, mock(InputTransferToken.class),
                        "inputHandleName", true /* isFocusable */);
        mWm.mEmbeddedWindowController.add(clientToken, embeddedWindow);

        // Initially not focused, should return null
        assertNull(mWm.mEmbeddedWindowController.getTopFocusedStandaloneEmbeddedWindow(
                mDefaultDisplay.mDisplayId));

        // When focused and standalone (no host window state), should return the embedded window
        embeddedWindow.setIsFocused(true);
        assertEquals(embeddedWindow,
                mWm.mEmbeddedWindowController.getTopFocusedStandaloneEmbeddedWindow(
                        mDefaultDisplay.mDisplayId));
        mWm.mEmbeddedWindowController.remove(clientToken);
    }
}
