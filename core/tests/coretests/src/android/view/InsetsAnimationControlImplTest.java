/*
 * Copyright (C) 2018 The Android Open Source Project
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

package android.view;

import static android.view.WindowInsets.Type.navigationBars;
import static android.view.WindowInsets.Type.statusBars;
import static android.view.WindowInsets.Type.systemBars;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.graphics.Insets;
import android.graphics.Matrix;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.SparseArray;
import android.view.SyncRtSurfaceTransactionApplier.SurfaceParams;
import android.view.animation.Interpolator;
import android.view.animation.LinearInterpolator;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;

/**
 * Tests for {@link InsetsAnimationControlImpl}.
 *
 * <p>Build/Install/Run:
 *  atest FrameworksCoreTests:InsetsAnimationControlImplTest
 *
 * <p>This test class is a part of Window Manager Service tests and specified in
 * {@link com.android.server.wm.test.filters.FrameworksTestsFilter}.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@RunWith(AndroidJUnit4.class)
public class InsetsAnimationControlImplTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final float FLOAT_COMPARISON_DELTA = 1e-6f;

    private static final int ID_STATUS_BAR = InsetsSource.createId(
            null /* owner */, 0 /* index */, statusBars());
    private static final int ID_NAVIGATION_BAR = InsetsSource.createId(
            null /* owner */, 0 /* index */, navigationBars());

    private InsetsAnimationControlImpl mController;

    private SurfaceSession mSession = new SurfaceSession();
    private SurfaceControl mStatusLeash;
    private SurfaceControl mNavLeash;
    private InsetsState mInsetsState;

    @Mock InsetsController mMockController;
    @Mock WindowInsetsAnimationControlListener mMockListener;

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        mStatusLeash = new SurfaceControl.Builder(mSession)
                .setName("testSurface")
                .build();
        mNavLeash = new SurfaceControl.Builder(mSession)
                .setName("testSurface")
                .build();
        mInsetsState = new InsetsState();
        mInsetsState.getOrCreateSource(ID_STATUS_BAR, statusBars())
                .setFrame(new Rect(0, 0, 500, 100));
        mInsetsState.getOrCreateSource(ID_NAVIGATION_BAR, navigationBars())
                .setFrame(new Rect(400, 0, 500, 500));
        InsetsSourceConsumer topConsumer = new InsetsSourceConsumer(ID_STATUS_BAR,
                WindowInsets.Type.statusBars(), mInsetsState, mMockController);
        topConsumer.setControl(
                new InsetsSourceControl(ID_STATUS_BAR, WindowInsets.Type.statusBars(),
                        mStatusLeash, true, new Point(0, 0), Insets.of(0, 100, 0, 0)),
                new int[1], new int[1], new int[1], new int[1]);

        InsetsSourceConsumer navConsumer = new InsetsSourceConsumer(ID_NAVIGATION_BAR,
                WindowInsets.Type.navigationBars(), mInsetsState, mMockController);
        navConsumer.setControl(
                new InsetsSourceControl(ID_NAVIGATION_BAR, WindowInsets.Type.navigationBars(),
                        mNavLeash, true, new Point(400, 0), Insets.of(0, 0, 100, 0)),
                new int[1], new int[1], new int[1], new int[1]);
        mMockController.setRequestedVisibleTypes(0, WindowInsets.Type.navigationBars());
        navConsumer.applyLocalVisibilityOverride();

        SparseArray<InsetsSourceControl> controls = new SparseArray<>();
        controls.put(ID_STATUS_BAR, topConsumer.getControl());
        controls.put(ID_NAVIGATION_BAR, navConsumer.getControl());
        InsetsAnimationSpec spec = new InsetsAnimationSpec() {
            @Override
            public long getDurationMs(boolean hasZeroInsetsIme) {
                return 10;
            }
            @Override
            public Interpolator getInsetsInterpolator(boolean hasZeroInsetsIme) {
                return new LinearInterpolator();
            }
        };

        mController = new InsetsAnimationControlImpl(controls,
                new Rect(0, 0, 500, 500), new Rect(0, 0, 500, 500),
                mInsetsState, mMockListener, systemBars(),
                mMockController, mMockController, spec /* insetsAnimationSpecCreator */,
                0 /* animationType */, 0 /* layoutInsetsDuringAnimation */, null /* translator */,
                null /* statsToken */, false /* hasAnimationCallback */,
                false /* fromPredictiveBack */);
        mController.setReadyDispatched(true);
    }

    @Test
    public void testGetters() {
        assertEquals(Insets.of(0, 100, 100, 0), mController.getShownStateInsets());
        assertEquals(Insets.of(0, 0, 0, 0), mController.getHiddenStateInsets());
        assertEquals(Insets.of(0, 100, 0, 0), mController.getCurrentInsets());
        assertEquals(systemBars(), mController.getTypes());
    }

    @Test
    public void testReady() {
        assertTrue(mController.isReady());
        assertFalse(mController.isFinished());
        assertFalse(mController.isCancelled());
    }

    @Test
    public void testChangeInsets() {
        mController.setInsetsAndAlpha(Insets.of(0, 30, 40, 0), 1f /* alpha */,
                0f /* fraction */);
        mController.applyChangeInsets(null /* outState */);
        assertEquals(Insets.of(0, 30, 40, 0), mController.getCurrentInsets());
        assertEquals(1f, mController.getCurrentAlpha(), FLOAT_COMPARISON_DELTA);

        ArgumentCaptor<SurfaceParams> captor = ArgumentCaptor.forClass(SurfaceParams.class);
        verify(mMockController).applySurfaceParams(captor.capture());
        List<SurfaceParams> params = captor.getAllValues();
        assertEquals(2, params.size());
        SurfaceParams first = params.get(0);
        SurfaceParams second = params.get(1);
        SurfaceParams topParams = first.surface == mStatusLeash ? first : second;
        SurfaceParams navParams = first.surface == mNavLeash ? first : second;
        assertPosition(topParams.matrix, new Rect(0, 0, 500, 100), new Rect(0, -70, 500, 30));
        assertPosition(navParams.matrix, new Rect(400, 0, 500, 500), new Rect(460, 0, 560, 500));
    }

    @Test
    public void testChangeAlphaNoInsets() {
        Insets initialInsets = mController.getCurrentInsets();
        mController.setInsetsAndAlpha(null, 0.5f, 0f /* fraction*/);
        mController.applyChangeInsets(null /* outState */);
        assertEquals(0.5f, mController.getCurrentAlpha(), FLOAT_COMPARISON_DELTA);
        assertEquals(initialInsets, mController.getCurrentInsets());
    }

    @Test
    public void testChangeInsetsAndAlpha() {
        mController.setInsetsAndAlpha(Insets.of(0, 30, 40, 0), 0.5f, 1f);
        mController.applyChangeInsets(null /* outState */);
        assertEquals(0.5f, mController.getCurrentAlpha(), FLOAT_COMPARISON_DELTA);
        assertEquals(Insets.of(0, 30, 40, 0), mController.getCurrentInsets());
    }

    @Test
    public void testFinishing() {
        when(mMockController.getState()).thenReturn(mInsetsState);
        mController.finish(true /* shown */);
        mController.applyChangeInsets(mInsetsState);
        assertEquals(Insets.of(0, 100, 100, 0), mController.getCurrentInsets());
        verify(mMockController).notifyFinished(eq(mController), eq(true /* shown */));
        assertFalse(mController.isReady());
        assertTrue(mController.isFinished());
        assertFalse(mController.isCancelled());
        verify(mMockListener).onFinished(mController);
    }

    @Test
    public void testCancelled() {
        mController.cancel();
        try {
            mController.setInsetsAndAlpha(Insets.NONE, 1f /*alpha */, 0f /* fraction */);
            fail("Expected exception to be thrown");
        } catch (IllegalStateException ignored) {
        }
        assertFalse(mController.isReady());
        assertFalse(mController.isFinished());
        assertTrue(mController.isCancelled());
        verify(mMockListener).onCancelled(mController);
        mController.finish(true /* shown */);
        verify(mMockListener, never()).onFinished(any());
    }

    @Test
    public void testCancelled_beforeReadyDispatched() {
        mController.setReadyDispatched(false);
        mController.cancel();
        assertFalse(mController.isReady());
        assertFalse(mController.isFinished());
        assertTrue(mController.isCancelled());
        verify(mMockListener).onCancelled(null);
        verify(mMockListener, never()).onFinished(any());
    }

    @Test
    public void testFinish_immediately() {
        when(mMockController.getState()).thenReturn(mInsetsState);
        doAnswer(invocation -> {
            mController.applyChangeInsets(mInsetsState);
            return null;
        }).when(mMockController).scheduleApplyChangeInsets(any());
        mController.finish(true /* shown */);
        assertEquals(Insets.of(0, 100, 100, 0), mController.getCurrentInsets());
        verify(mMockController).notifyFinished(eq(mController), eq(true /* shown */));
        assertFalse(mController.isReady());
        assertTrue(mController.isFinished());
        assertFalse(mController.isCancelled());
        verify(mMockListener).onFinished(mController);
    }

    @Test
    public void testPerceptible_insets() {
        mController.setInsetsAndAlpha(mController.getHiddenStateInsets(), 1f, 1f);
        verify(mMockController).reportPerceptible(systemBars(), false);

        mController.setInsetsAndAlpha(mController.getShownStateInsets(), 1f, 1f);
        verify(mMockController).reportPerceptible(systemBars(), true);
    }

    @Test
    public void testPerceptible_alpha() {
        mController.setInsetsAndAlpha(mController.getShownStateInsets(), 0f, 1f);
        verify(mMockController).reportPerceptible(systemBars(), false);

        mController.setInsetsAndAlpha(mController.getShownStateInsets(), 1f, 1f);
        verify(mMockController).reportPerceptible(systemBars(), true);
    }

    /**
     * Tests that {@link InsetsAnimationControlImpl#applyChangeInsets} correctl y updates
     * controls that are not associated with any side (SIDE_NONE), such as floating IMEs.
     */
    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_UPDATE_SIDE_NONE_LEASHES_DURING_ANIMATION)
    public void testChangeInsets_sideNone() {
        // Initialize a control with Insets.NONE hint, which maps to SIDE_NONE.
        // This simulates a floating IME or other overlay that doesn't push from a specific side.
        int id = InsetsSource.createId(null, 1, statusBars());
        InsetsSourceControl control = new InsetsSourceControl(id, statusBars(),
                mStatusLeash, true, new Point(0, 0), Insets.NONE /* insetsHint */);

        mInsetsState.getOrCreateSource(id, statusBars()).setFrame(new Rect(0, 0, 100, 100));

        SparseArray<InsetsSourceControl> controls = new SparseArray<>();
        controls.put(control.getId(), control);

        InsetsAnimationSpec spec = new InsetsAnimationSpec() {
            @Override
            public long getDurationMs(boolean hasZeroInsetsIme) {
                return 10;
            }

            @Override
            public Interpolator getInsetsInterpolator(boolean hasZeroInsetsIme) {
                return new LinearInterpolator();
            }
        };

        // Create a local controller instance for this specific scenario.
        InsetsAnimationControlImpl controller = new InsetsAnimationControlImpl(controls,
                null, null, mInsetsState, mMockListener, statusBars(),
                mMockController, mMockController, spec,
                0, 0, null, null, false, false);
        controller.setReadyDispatched(true);

        // Apply a change with 0.5 alpha and 0.5 fraction so that the leash is visible.
        controller.setInsetsAndAlpha(Insets.NONE, 0.5f, 0.5f);
        controller.applyChangeInsets(null);

        // Capture the SurfaceParams to verify the leash was updated correctly.
        ArgumentCaptor<SurfaceParams> captor = ArgumentCaptor.forClass(SurfaceParams.class);
        verify(mMockController).applySurfaceParams(captor.capture());

        // Verify that the alpha and visibility were applied to the SIDE_NONE control.
        assertEquals(1, captor.getAllValues().size());
        assertEquals(0.5f, captor.getValue().alpha, FLOAT_COMPARISON_DELTA);
        assertTrue(captor.getValue().visible);
    }

    private void assertPosition(Matrix m, Rect original, Rect transformed) {
        RectF rect = new RectF(original);
        rect.offsetTo(0, 0);
        m.mapRect(rect);
        rect.round(original);
        assertEquals(original, transformed);
    }
}
