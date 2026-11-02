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

import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.graphics.Rect;
import android.os.Binder;
import android.os.InputConfig;
import android.platform.test.annotations.Presubmit;
import android.view.InputWindowHandle;
import android.view.SurfaceControl;
import android.window.ITaskOrganizer;
import android.window.WindowContainerTransaction;

import androidx.test.filters.SmallTest;

import com.android.testing.wm.util.StubTransaction;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

/**
 * Test class for {@link TaskInputSink}.
 *
 * Build/Install/Run:
 * atest WmTests:TaskInputSinkTests
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class TaskInputSinkTests extends WindowTestsBase {

    private Task mTaskSpy;
    private TaskInputSink mTaskInputSinkSpy;

    @Before
    public void setUp() throws Exception {
        mTaskSpy = spy(createTask(mDisplayContent));
        mTaskInputSinkSpy = spy(new TaskInputSink(mTaskSpy));
    }

    @Test
    public void testApplyChangesToSurface_inTransition_allowPassthrough() {
        final SurfaceControl.Transaction t = mTaskSpy.getPendingTransaction();
        when(mTaskSpy.inTransition()).thenReturn(true);

        Mockito.reset(t);
        mTaskInputSinkSpy.applyChangesToSurfaceIfChanged(t);
        ArgumentCaptor<InputWindowHandle> inputWindowHandleArgumentCaptor =
                ArgumentCaptor.forClass(InputWindowHandle.class);
        verify(t).setInputWindowInfo(any(), inputWindowHandleArgumentCaptor.capture());

        int inputConfig = inputWindowHandleArgumentCaptor.getValue().inputConfig;
        assertThat(inputConfig & InputConfig.NOT_TOUCHABLE)
                .isEqualTo(InputConfig.NOT_TOUCHABLE);
    }

    @Test
    public void testApplyChangesToSurface_notInTransition_disallowPassthrough() {
        final SurfaceControl.Transaction t = mTaskSpy.getPendingTransaction();
        when(mTaskSpy.inTransition()).thenReturn(false);

        Mockito.reset(t);
        mTaskInputSinkSpy.applyChangesToSurfaceIfChanged(t);
        ArgumentCaptor<InputWindowHandle> inputWindowHandleArgumentCaptor =
                ArgumentCaptor.forClass(InputWindowHandle.class);
        verify(t).setInputWindowInfo(any(), inputWindowHandleArgumentCaptor.capture());

        int inputConfig = inputWindowHandleArgumentCaptor.getValue().inputConfig;
        assertThat(inputConfig & InputConfig.NOT_TOUCHABLE).isEqualTo(InputConfig.DEFAULT);
    }

    @Test
    public void testApplyChangesToSurface_firstApply_cropsToTaskSize() {
        final Rect displayBounds = new Rect(mDisplayContent.getBounds());
        final Task task = createFreeformTask(getHalfDisplayBounds());
        final TaskInputSink sink = new TaskInputSink(task);
        final SurfaceControl.Transaction t = task.getPendingTransaction();

        Mockito.reset(t);
        sink.applyChangesToSurfaceIfChanged(t);

        // The crop equals the size of the freeform Task, which is smaller than the display.
        final Rect bounds = task.getBounds();
        assertThat(task.getWindowingMode()).isEqualTo(WINDOWING_MODE_FREEFORM);
        assertThat(bounds.isEmpty()).isFalse();
        assertThat(bounds.width()).isLessThan(displayBounds.width());
        assertThat(bounds.height()).isLessThan(displayBounds.height());
        verify(t).setWindowCrop(eq(sink.getSurfaceControl()), eq(bounds.width()),
                eq(bounds.height()));
    }

    @Test
    public void testApplyChangesToSurface_boundsChangedWithoutTransition_updatesCrop() {
        // WindowOrganizerController drops WCT changes on non-organized containers, so organize
        // the Task like Shell does for freeform Tasks.
        registerMockTaskOrganizer();
        final Task task = createFreeformTask(getHalfDisplayBounds());
        assertThat(task.isOrganized()).isTrue();
        final int oldWidth = task.getBounds().width();
        final TaskInputSink sink = new TaskInputSink(task);
        final SurfaceControl.Transaction t = task.getPendingTransaction();
        Mockito.reset(t);
        sink.applyChangesToSurfaceIfChanged(t);
        final ArgumentCaptor<InputWindowHandle> captor =
                ArgumentCaptor.forClass(InputWindowHandle.class);
        verify(t).setInputWindowInfo(eq(sink.getSurfaceControl()), captor.capture());
        assertThat(captor.getValue().inputConfig & InputConfig.NOT_TOUCHABLE)
                .isEqualTo(InputConfig.DEFAULT);

        // Resize the Task through a WindowContainerTransaction that is not part of a
        // transition, like a freeform drag-resize from Shell.
        final Rect displayBounds = mDisplayContent.getBounds();
        final Rect requestedBounds = new Rect(0, 0, displayBounds.width() * 3 / 4,
                displayBounds.height() / 2);
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.setBounds(task.mRemoteToken.toWindowContainerToken(), requestedBounds);
        mWm.mAtmService.mWindowOrganizerController.applyTransaction(wct);
        assertThat(task.inTransition()).isFalse();
        final Rect newBounds = new Rect(task.getBounds());
        assertThat(newBounds.width()).isNotEqualTo(oldWidth);

        Mockito.reset(t);
        sink.applyChangesToSurfaceIfChanged(t);

        // The crop follows the new size even though the input window did not change, so the
        // sink stays touchable (no NOT_TOUCHABLE update is sent).
        verify(t).setWindowCrop(eq(sink.getSurfaceControl()), eq(newBounds.width()),
                eq(newBounds.height()));
        verify(t, never()).setInputWindowInfo(any(), any());
    }

    @Test
    public void testApplyChangesToSurface_sizeUnchanged_noRedundantCrop() {
        final Rect initialBounds = getHalfDisplayBounds();
        final Task task = createFreeformTask(initialBounds);
        final Rect oldBounds = new Rect(task.getBounds());
        final TaskInputSink sink = new TaskInputSink(task);
        final SurfaceControl.Transaction t = task.getPendingTransaction();
        sink.applyChangesToSurfaceIfChanged(t);

        // Moving the Task without resizing it does not change the Task-local crop.
        final Rect movedBounds = new Rect(initialBounds);
        movedBounds.offset(initialBounds.width() / 4, initialBounds.height() / 4);
        task.setBounds(movedBounds);
        final Rect newBounds = task.getBounds();
        assertThat(newBounds.width()).isEqualTo(oldBounds.width());
        assertThat(newBounds.height()).isEqualTo(oldBounds.height());
        Mockito.reset(t);
        sink.applyChangesToSurfaceIfChanged(t);
        sink.applyChangesToSurfaceIfChanged(t);

        verify(t, never()).setWindowCrop(any(SurfaceControl.class), anyInt(), anyInt());
    }

    @Test
    public void testApplyChangesToSurface_emptyBounds_skipsUpdate() {
        final SurfaceControl.Transaction t = mTaskSpy.getPendingTransaction();
        when(mTaskSpy.inTransition()).thenReturn(false);
        doReturn(new Rect()).when(mTaskSpy).getBounds();

        Mockito.reset(t);
        mTaskInputSinkSpy.applyChangesToSurfaceIfChanged(t);

        // Nothing is created or applied while the Task has no size.
        assertThat(mTaskInputSinkSpy.getSurfaceControl()).isNull();
        verify(t, never()).setWindowCrop(any(SurfaceControl.class), anyInt(), anyInt());
        verify(t, never()).setInputWindowInfo(any(), any());

        // Once the bounds are non-empty, the sink is created touchable and cropped.
        doReturn(new Rect(0, 0, 300, 400)).when(mTaskSpy).getBounds();
        Mockito.reset(t);
        mTaskInputSinkSpy.applyChangesToSurfaceIfChanged(t);

        final SurfaceControl surface = mTaskInputSinkSpy.getSurfaceControl();
        verify(t).setWindowCrop(eq(surface), eq(300), eq(400));
        final ArgumentCaptor<InputWindowHandle> captor =
                ArgumentCaptor.forClass(InputWindowHandle.class);
        verify(t).setInputWindowInfo(eq(surface), captor.capture());
        assertThat(captor.getValue().inputConfig & InputConfig.NOT_TOUCHABLE)
                .isEqualTo(InputConfig.DEFAULT);

        // If the bounds become empty again, the sink keeps its previous crop and input window,
        // and an empty crop is never sent.
        doReturn(new Rect()).when(mTaskSpy).getBounds();
        Mockito.reset(t);
        mTaskInputSinkSpy.applyChangesToSurfaceIfChanged(t);

        assertThat(mTaskInputSinkSpy.getSurfaceControl()).isSameInstanceAs(surface);
        verify(t, never()).setWindowCrop(any(SurfaceControl.class), anyInt(), anyInt());
        verify(t, never()).setInputWindowInfo(any(), any());

        // Non-empty bounds resume the crop and input updates.
        doReturn(new Rect(0, 0, 500, 600)).when(mTaskSpy).getBounds();
        when(mTaskSpy.inTransition()).thenReturn(true);
        Mockito.reset(t);
        mTaskInputSinkSpy.applyChangesToSurfaceIfChanged(t);

        verify(t).setWindowCrop(eq(surface), eq(500), eq(600));
        final ArgumentCaptor<InputWindowHandle> resumedCaptor =
                ArgumentCaptor.forClass(InputWindowHandle.class);
        verify(t).setInputWindowInfo(eq(surface), resumedCaptor.capture());
        assertThat(resumedCaptor.getValue().inputConfig & InputConfig.NOT_TOUCHABLE)
                .isEqualTo(InputConfig.NOT_TOUCHABLE);
    }

    @Test
    public void testApplyChangesToSurface_afterRelease_cropAndInputInfoReapplied() {
        final Task task = createFreeformTask(getHalfDisplayBounds());
        final TaskInputSink sink = new TaskInputSink(task);
        final SurfaceControl.Transaction t = task.getPendingTransaction();
        sink.applyChangesToSurfaceIfChanged(t);
        final SurfaceControl oldSurface = sink.getSurfaceControl();

        sink.releaseSurfaceControl();
        assertThat(sink.getSurfaceControl()).isNull();
        Mockito.reset(t);
        sink.applyChangesToSurfaceIfChanged(t);

        final SurfaceControl newSurface = sink.getSurfaceControl();
        assertThat(newSurface).isNotNull();
        assertThat(newSurface).isNotSameInstanceAs(oldSurface);
        final Rect bounds = task.getBounds();
        verify(t).setWindowCrop(eq(newSurface), eq(bounds.width()), eq(bounds.height()));
        // The new surface must also get the input window, even though it did not change.
        verify(t).setInputWindowInfo(eq(newSurface), any());
    }

    @Test
    public void testMigrateToNewSurfaceControl_recreatesSinkUnderNewTaskSurface() {
        final Task task = createFreeformTask(getHalfDisplayBounds());
        spyOn(task);
        final TaskInputSink sink = new TaskInputSink(task);
        task.mTaskInputSink = sink;
        final SurfaceControl.Transaction t = task.getPendingTransaction();
        sink.applyChangesToSurfaceIfChanged(t);
        final SurfaceControl oldSinkSurface = sink.getSurfaceControl();
        final SurfaceControl oldTaskSurface = task.getSurfaceControl();
        assertThat(oldSinkSurface).isNotNull();

        // The old sink is removed in the migration transaction, not left under the removed
        // Task surface.
        final SurfaceControl.Transaction migrateT = spy(StubTransaction.class);
        task.migrateToNewSurfaceControl(migrateT);

        assertThat(task.getSurfaceControl()).isNotSameInstanceAs(oldTaskSurface);
        verify(migrateT).remove(oldSinkSurface);
        assertThat(sink.getSurfaceControl()).isNull();

        // Releasing before the sink is re-created does not remove the old surface again.
        Mockito.reset(t);
        sink.releaseSurfaceControl();
        verify(t, never()).remove(any());

        // The next apply re-creates the sink as a child of the new Task surface, with its input
        // window and crop.
        clearInvocations(task);
        Mockito.reset(t);
        sink.applyChangesToSurfaceIfChanged(t);

        verify(task).makeChildSurface(null);
        final SurfaceControl newSinkSurface = sink.getSurfaceControl();
        assertThat(newSinkSurface).isNotNull();
        assertThat(newSinkSurface).isNotSameInstanceAs(oldSinkSurface);
        final Rect bounds = task.getBounds();
        verify(t).setWindowCrop(eq(newSinkSurface), eq(bounds.width()), eq(bounds.height()));
        verify(t).setInputWindowInfo(eq(newSinkSurface), any());

        // Releasing after the sink is re-created removes only the new surface.
        Mockito.reset(t);
        sink.releaseSurfaceControl();
        verify(t).remove(newSinkSurface);
        verify(t, never()).remove(oldSinkSurface);
        assertThat(sink.getSurfaceControl()).isNull();
    }

    /**
     * Creates a freeform Task with the given bounds. The minimal Task size is lifted so that the
     * requested bounds are not enlarged by {@link Task#adjustForMinimalTaskDimensions}. Callers
     * should still read back {@link Task#getBounds()} for the resolved bounds.
     */
    private Task createFreeformTask(Rect bounds) {
        removeGlobalMinSizeRestriction();
        final Task task = createTask(mDisplayContent, WINDOWING_MODE_FREEFORM,
                ACTIVITY_TYPE_STANDARD);
        task.setBounds(bounds);
        return task;
    }

    /** Returns bounds of half the display size, anchored at the display's top-left corner. */
    private Rect getHalfDisplayBounds() {
        final Rect displayBounds = mDisplayContent.getBounds();
        return new Rect(displayBounds.left, displayBounds.top,
                displayBounds.left + displayBounds.width() / 2,
                displayBounds.top + displayBounds.height() / 2);
    }

    /**
     * Registers a mock {@link ITaskOrganizer}, so that root Tasks created afterwards are
     * organized and accept {@link WindowContainerTransaction} changes.
     */
    private void registerMockTaskOrganizer() {
        final ITaskOrganizer organizer = mock(ITaskOrganizer.class);
        when(organizer.asBinder()).thenReturn(new Binder());
        mAtm.mTaskOrganizerController.registerTaskOrganizer(organizer);
    }
}
