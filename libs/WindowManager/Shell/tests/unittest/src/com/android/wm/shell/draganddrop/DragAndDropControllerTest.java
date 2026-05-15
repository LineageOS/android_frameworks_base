/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.wm.shell.draganddrop;

import static android.content.ClipDescription.MIMETYPE_APPLICATION_SHORTCUT;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.DragEvent.ACTION_DRAG_ENDED;
import static android.view.DragEvent.ACTION_DRAG_ENTERED;
import static android.view.DragEvent.ACTION_DRAG_EXITED;
import static android.view.DragEvent.ACTION_DRAG_LOCATION;
import static android.view.DragEvent.ACTION_DRAG_STARTED;
import static android.view.DragEvent.ACTION_DROP;

import static com.android.wm.shell.draganddrop.DragTestUtils.createAppClipData;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.kotlin.MatchersKt.eq;

import android.app.ActivityManager;
import android.app.ActivityTaskManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.Intent;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.view.Display;
import android.view.DragEvent;
import android.view.SurfaceControl;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.logging.UiEventLogger;
import com.android.launcher3.icons.IconProvider;
import com.android.wm.shell.Flags;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.bubbles.bar.DragToBubbleController;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.shared.bubbles.BubbleFeatureConfig;
import com.android.wm.shell.shared.desktopmode.FakeDesktopState;
import com.android.wm.shell.sysui.ShellCommandHandler;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.transition.Transitions;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.function.Consumer;

/**
 * Tests for the drag and drop controller.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class DragAndDropControllerTest extends ShellTestCase {

    @Mock
    private ShellInit mShellInit;
    @Mock
    private ShellController mShellController;
    @Mock
    private ShellCommandHandler mShellCommandHandler;
    @Mock
    private ShellTaskOrganizer mShellTaskOrganizer;
    @Mock
    private DisplayController mDisplayController;
    @Mock
    private UiEventLogger mUiEventLogger;
    @Mock
    private DragAndDropController.DragAndDropListener mDragAndDropListener;
    @Mock
    private IconProvider mIconProvider;
    @Mock
    private ShellExecutor mMainExecutor;
    @Mock
    private Transitions mTransitions;
    @Mock
    private GlobalDragListener mGlobalDragListener;
    @Mock
    private BubbleFeatureConfig mBubbleFeatureConfig;
    @Mock
    private DragToBubbleController mDragToBubbleController;
    @Mock
    private ActivityTaskManager mActivityTaskManager;
    private FakeDesktopState mDesktopState;

    private DragAndDropController mController;

    @Before
    public void setUp() throws RemoteException {
        mDesktopState = new FakeDesktopState();
        MockitoAnnotations.initMocks(this);

        mController = new DragAndDropController(mContext, mShellInit, mShellController,
                mShellCommandHandler, mShellTaskOrganizer, mDisplayController, mUiEventLogger,
                mIconProvider, mGlobalDragListener, mTransitions, () -> mDragToBubbleController,
                mMainExecutor, mDesktopState, mBubbleFeatureConfig, mActivityTaskManager);
        mController.onInit();
    }

    @Test
    public void instantiateController_addInitCallback() {
        verify(mShellInit, times(1)).addInitCallback(any(), any());
    }

    @Test
    public void testIgnoreNonDefaultDisplays() {
        final int nonDefaultDisplayId = 12345;
        final View view = setupViewWithDisplay(nonDefaultDisplayId);

        // Expect no per-display layout to be added
        mController.onDisplayAdded(nonDefaultDisplayId);
        assertFalse(mController.onDrag(view, mock(DragEvent.class)));
    }

    @Test
    public void testListenerOnDragStarted() {
        final View view = setupViewWithDisplay(DEFAULT_DISPLAY);

        final ClipData clipData = createAppClipData(MIMETYPE_APPLICATION_SHORTCUT);
        final DragEvent event = mock(DragEvent.class);
        doReturn(ACTION_DRAG_STARTED).when(event).getAction();
        doReturn(clipData).when(event).getClipData();
        doReturn(clipData.getDescription()).when(event).getClipDescription();

        mController.addListener(mDragAndDropListener);

        // Ensure there's a target so that onDrag will execute
        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), mock(DragLayout.class));

        // Verify the listener is called on a valid drag action.
        mController.onDrag(view, event);
        verify(mDragAndDropListener, times(1)).onDragStarted();

        // Verify the listener isn't called after removal.
        reset(mDragAndDropListener);
        mController.removeListener(mDragAndDropListener);
        mController.onDrag(view, event);
        verify(mDragAndDropListener, never()).onDragStarted();
    }

    @Test
    public void testOnDragStarted_withNoClipDataOrDescription() {
        final View view = setupViewWithDisplay(DEFAULT_DISPLAY);

        final DragEvent event = mock(DragEvent.class);
        doReturn(ACTION_DRAG_STARTED).when(event).getAction();
        doReturn(null).when(event).getClipData();
        doReturn(null).when(event).getClipDescription();

        // Ensure there's a target so that onDrag will execute
        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), mock(DragLayout.class));

        // Verify the listener is called on a valid drag action.
        mController.onDrag(view, event);
    }

    @EnableFlags(Flags.FLAG_ENABLE_CREATE_ANY_BUBBLE)
    @Test
    public void testOnInit_addBubblesListener_enabled() {
        when(mBubbleFeatureConfig.areAppBubblesSupported()).thenReturn(true);

        mController = spy(new DragAndDropController(mContext, mShellInit, mShellController,
                mShellCommandHandler, mShellTaskOrganizer, mDisplayController, mUiEventLogger,
                mIconProvider, mGlobalDragListener, mTransitions, () -> mDragToBubbleController,
                mMainExecutor, mDesktopState, mBubbleFeatureConfig, mActivityTaskManager));

        mController.onInit();

        verify(mController).addListener(mDragToBubbleController);
    }

    @EnableFlags(Flags.FLAG_ENABLE_CREATE_ANY_BUBBLE)
    @Test
    public void testOnInit_addBubblesListener_disabled() {
        when(mBubbleFeatureConfig.areAppBubblesSupported()).thenReturn(false);

        mController = spy(new DragAndDropController(mContext, mShellInit, mShellController,
                mShellCommandHandler, mShellTaskOrganizer, mDisplayController, mUiEventLogger,
                mIconProvider, mGlobalDragListener, mTransitions, () -> mDragToBubbleController,
                mMainExecutor, mDesktopState, mBubbleFeatureConfig, mActivityTaskManager));

        mController.onInit();

        verify(mController, never()).addListener(mDragToBubbleController);
    }

    @Test
    public void testOnCrossWindowDrop_reordersWithIncludingParents() {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.token = mock(WindowContainerToken.class);

        mController.onCrossWindowDrop(taskInfo);

        ArgumentCaptor<WindowContainerTransaction> wctCaptor =
                ArgumentCaptor.forClass(WindowContainerTransaction.class);
        // Verify that a transition is started with the expected transaction
        verify(mTransitions)
                .startTransition(eq(WindowManager.TRANSIT_TO_FRONT), wctCaptor.capture(), any());

        // Verify the transaction contains the reorder operation with includingParents=true
        WindowContainerTransaction wct = wctCaptor.getValue();
        List<WindowContainerTransaction.HierarchyOp> ops = wct.getHierarchyOps();
        assertEquals(1, ops.size());
        WindowContainerTransaction.HierarchyOp op = ops.get(0);
        assertEquals(
                WindowContainerTransaction.HierarchyOp.HIERARCHY_OP_TYPE_REORDER, op.getType());
        assertTrue("Reorder should include parents", op.includingParents());
    }

    @Test
    public void testDragLayoutUpdatesForAppLaunches() {
        final View view = setupViewWithDisplay(DEFAULT_DISPLAY);
        final ClipData clipData = createAppLaunchClipData();
        final DragEvent event = mock(DragEvent.class);
        final SurfaceControl dragSurface = mock(SurfaceControl.class);
        doReturn(dragSurface).when(event).getDragSurface();
        doReturn(clipData).when(event).getClipData();
        doReturn(clipData.getDescription()).when(event).getClipDescription();

        // Add a listener to verify listeners do get notified
        mController.addListener(mDragAndDropListener);

        final DragLayout dragLayout = mock(DragLayout.class);
        // Ensure there's a target so that onDrag will execute
        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), dragLayout);

        doReturn(ACTION_DRAG_STARTED).when(event).getAction();
        mController.onDrag(view, event);
        verify(dragLayout).prepare(any(), any());
        verify(mDragAndDropListener, times(1)).onDragStarted();

        doReturn(ACTION_DRAG_ENTERED).when(event).getAction();
        mController.onDrag(view, event);
        verify(dragLayout).show();

        doReturn(ACTION_DRAG_LOCATION).when(event).getAction();
        mController.onDrag(view, event);
        verify(dragLayout).update(eq(event));
        reset(dragLayout);

        doReturn(ACTION_DROP).when(event).getAction();
        mController.onDrag(view, event);
        verify(dragLayout).update(eq(event));

        doReturn(ACTION_DRAG_EXITED).when(event).getAction();
        mController.onDrag(view, event);
        verify(dragLayout).hide(eq(event), eq(null));
        reset(dragLayout);

        doReturn(ACTION_DRAG_ENDED).when(event).getAction();
        mController.onDrag(view, event);
        verify(mDragAndDropListener, times(1)).onDragEnded();
        verify(dragLayout).hide(eq(event), any());
    }

    @EnableFlags(Flags.FLAG_ENABLE_DRAG_OUT_OF_BUBBLE)
    @Test
    public void testDragLayoutIgnoredForData() {
        final View view = setupViewWithDisplay(DEFAULT_DISPLAY);
        final ClipData clipData = createDataClipData();
        final DragEvent event = mock(DragEvent.class);
        final SurfaceControl dragSurface = mock(SurfaceControl.class);
        doReturn(dragSurface).when(event).getDragSurface();
        doReturn(clipData).when(event).getClipData();
        doReturn(clipData.getDescription()).when(event).getClipDescription();

        // Add a listener to verify listeners do get notified
        mController.addListener(mDragAndDropListener);

        final DragLayout dragLayout = mock(DragLayout.class);
        // Ensure there's a target so that onDrag will execute
        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), dragLayout);

        doReturn(ACTION_DRAG_STARTED).when(event).getAction();
        mController.onDrag(view, event);
        verify(mDragAndDropListener, times(1)).onDragStarted();

        doReturn(ACTION_DRAG_ENTERED).when(event).getAction();
        mController.onDrag(view, event);

        doReturn(ACTION_DRAG_LOCATION).when(event).getAction();
        mController.onDrag(view, event);

        doReturn(ACTION_DROP).when(event).getAction();
        mController.onDrag(view, event);

        doReturn(ACTION_DRAG_EXITED).when(event).getAction();
        mController.onDrag(view, event);

        doReturn(ACTION_DRAG_ENDED).when(event).getAction();
        mController.onDrag(view, event);
        verify(mDragAndDropListener, times(1)).onDragEnded();

        verifyNoInteractions(dragLayout);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_DRAG_OUT_OF_BUBBLE)
    public void testOnDragStarted_dataDrag_flagDisabled_returnsFalse() {
        final View view = setupViewWithDisplay(DEFAULT_DISPLAY);
        final ClipData clipData = createDataClipData();
        final DragEvent event = mock(DragEvent.class);
        doReturn(ACTION_DRAG_STARTED).when(event).getAction();
        doReturn(clipData).when(event).getClipData();
        doReturn(clipData.getDescription()).when(event).getClipDescription();

        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), mock(DragLayout.class));

        assertFalse(mController.onDrag(view, event));
    }

    @Test
    public void testOnDragStarted_isDesktopDrag_returnsFalse() {
        mDesktopState.setCanEnterDesktopMode(true);
        final View view = setupViewWithDisplay(DEFAULT_DISPLAY);
        final ClipData clipData = createAppLaunchClipData();
        final DragEvent event = mock(DragEvent.class);
        doReturn(ACTION_DRAG_STARTED).when(event).getAction();
        doReturn(clipData).when(event).getClipData();
        doReturn(clipData.getDescription()).when(event).getClipDescription();

        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), mock(DragLayout.class));

        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.configuration.windowConfiguration.setWindowingMode(
                android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM);
        taskInfo.isVisible = true;
        when(mActivityTaskManager.getTasks(anyInt(), anyBoolean()))
                .thenReturn(java.util.Collections.singletonList(taskInfo));

        assertFalse(mController.onDrag(view, event));
    }

    @Test
    public void testOnDragStarted_duringActiveDrag_returnsFalse() {
        final View view = setupViewWithDisplay(DEFAULT_DISPLAY);
        final ClipData clipData = createAppLaunchClipData();
        final DragEvent event = mock(DragEvent.class);
        doReturn(ACTION_DRAG_STARTED).when(event).getAction();
        doReturn(clipData).when(event).getClipData();
        doReturn(clipData.getDescription()).when(event).getClipDescription();

        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), mock(DragLayout.class));

        // First drag start succeeds
        assertTrue(mController.onDrag(view, event));

        // Second drag start during active drag fails
        assertFalse(mController.onDrag(view, event));
    }

    @Test
    public void testOnTaskVanished_baseIntentNull_doesNothing() {
        final DragLayout dragLayout = mock(DragLayout.class);
        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), dragLayout);

        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.baseIntent = null;
        mController.onTaskVanished(taskInfo);

        verifyNoInteractions(dragLayout);
    }

    @Test
    public void testOnTaskVanished_notHandlingDrag_doesNothing() {
        final DragLayout dragLayout = mock(DragLayout.class);
        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), dragLayout);

        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.baseIntent = new Intent();
        mController.onTaskVanished(taskInfo);

        verifyNoInteractions(dragLayout);
    }

    @Test
    public void testOnTaskVanished_handlingDrag_updatesSession() {
        final View view = setupViewWithDisplay(DEFAULT_DISPLAY);
        final ClipData clipData = createAppLaunchClipData();
        final DragEvent event = mock(DragEvent.class);
        doReturn(ACTION_DRAG_STARTED).when(event).getAction();
        doReturn(clipData).when(event).getClipData();
        doReturn(clipData.getDescription()).when(event).getClipDescription();

        final DragLayout dragLayout = mock(DragLayout.class);
        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), dragLayout);

        mController.onDrag(view, event);

        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.baseIntent = new Intent();
        taskInfo.taskId = 123;
        mController.onTaskVanished(taskInfo);

        verify(dragLayout).updateSession(any());
    }

    @Test
    public void testOnDrag_actionDrop_returnsTrue() {
        final View view = setupViewWithDisplay(DEFAULT_DISPLAY);
        final ClipData clipData = createAppLaunchClipData();
        final DragEvent event = mock(DragEvent.class);
        final SurfaceControl dragSurface = mock(SurfaceControl.class);
        doReturn(dragSurface).when(event).getDragSurface();
        doReturn(clipData).when(event).getClipData();
        doReturn(clipData.getDescription()).when(event).getClipDescription();

        final DragLayout dragLayout = mock(DragLayout.class);
        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), dragLayout);

        doReturn(ACTION_DRAG_STARTED).when(event).getAction();
        assertTrue(mController.onDrag(view, event));

        doReturn(ACTION_DROP).when(event).getAction();
        when(dragLayout.drop(any(), any(), any(), any())).thenReturn(true);
        assertTrue(mController.onDrag(view, event));
    }

    @Test
    public void testOnDrag_actionDrop_returnsFalse() {
        final View view = setupViewWithDisplay(DEFAULT_DISPLAY);
        final ClipData clipData = createAppLaunchClipData();
        final DragEvent event = mock(DragEvent.class);
        final SurfaceControl dragSurface = mock(SurfaceControl.class);
        doReturn(dragSurface).when(event).getDragSurface();
        doReturn(clipData).when(event).getClipData();
        doReturn(clipData.getDescription()).when(event).getClipDescription();

        final DragLayout dragLayout = mock(DragLayout.class);
        mController.addDisplayDropTarget(0, mContext, mock(WindowManager.class),
                mock(FrameLayout.class), dragLayout);

        doReturn(ACTION_DRAG_STARTED).when(event).getAction();
        assertTrue(mController.onDrag(view, event));

        doReturn(ACTION_DROP).when(event).getAction();
        when(dragLayout.drop(any(), any(), any(), any())).thenReturn(false);
        assertFalse(mController.onDrag(view, event));
    }

    @Test
    public void testOnUnhandledDrop_noLaunchIntent_finishesFalse() {
        DragEvent dragEvent = mock(DragEvent.class);
        Consumer<Boolean> onFinishCallback = mock(Consumer.class);
        when(dragEvent.getClipData()).thenReturn(null);

        mController.onUnhandledDrop(dragEvent, onFinishCallback);

        verify(onFinishCallback).accept(false);
    }

    @Test
    public void testOnUnhandledDrop_withLaunchIntent_unhandledByListener_finishesFalse() {
        DragEvent dragEvent = mock(DragEvent.class);
        Consumer<Boolean> onFinishCallback = mock(Consumer.class);
        PendingIntent pendingIntent = DragTestUtils.createLaunchableIntent(mContext);
        ClipData clipData = DragTestUtils.createIntentClipData(pendingIntent);
        when(dragEvent.getClipData()).thenReturn(clipData);
        when(dragEvent.getClipDescription()).thenReturn(clipData.getDescription());
        when(dragEvent.getDragFlags()).thenReturn(
                View.DRAG_FLAG_START_INTENT_SENDER_ON_UNHANDLED_DRAG);

        mController.addListener(mDragAndDropListener);
        when(mDragAndDropListener.onUnhandledDrag(any(), anyInt(), any(), any())).thenReturn(false);

        mController.onUnhandledDrop(dragEvent, onFinishCallback);

        verify(onFinishCallback).accept(false);
    }

    @Test
    public void testOnUnhandledDrop_withLaunchIntent_handledByListener_doesNotFinishFalse() {
        DragEvent dragEvent = mock(DragEvent.class);
        Consumer<Boolean> onFinishCallback = mock(Consumer.class);
        PendingIntent pendingIntent = DragTestUtils.createLaunchableIntent(mContext);
        ClipData clipData = DragTestUtils.createIntentClipData(pendingIntent);
        when(dragEvent.getClipData()).thenReturn(clipData);
        when(dragEvent.getClipDescription()).thenReturn(clipData.getDescription());
        when(dragEvent.getDragFlags()).thenReturn(
                View.DRAG_FLAG_START_INTENT_SENDER_ON_UNHANDLED_DRAG);

        mController.addListener(mDragAndDropListener);
        when(mDragAndDropListener.onUnhandledDrag(any(), anyInt(), any(), any())).thenReturn(true);

        mController.onUnhandledDrop(dragEvent, onFinishCallback);

        verify(onFinishCallback, never()).accept(false);
    }

    private ClipData createAppLaunchClipData() {
        ClipDescription clipDescription = new ClipDescription(MIMETYPE_APPLICATION_SHORTCUT,
                new String[] { MIMETYPE_APPLICATION_SHORTCUT });
        Intent i = new Intent();
        i.putExtra(Intent.EXTRA_PACKAGE_NAME, "pkg");
        i.putExtra(Intent.EXTRA_SHORTCUT_ID, "shortcutId");
        i.putExtra(Intent.EXTRA_USER, android.os.Process.myUserHandle());
        ClipData.Item item = new ClipData.Item(i);
        return new ClipData(clipDescription, item);
    }

    private ClipData createDataClipData() {
        String tag = "drag-n-drop-rocks";
        ClipData.Item item = new ClipData.Item(tag);
        return new ClipData(tag,
                new String[] { ClipDescription.MIMETYPE_TEXT_PLAIN },
                item);
    }

    private View setupViewWithDisplay(int displayId) {
        final View view = mock(View.class);
        final Display display = mock(Display.class);
        doReturn(display).when(view).getDisplay();
        doReturn(displayId).when(display).getDisplayId();
        return view;
    }

}
