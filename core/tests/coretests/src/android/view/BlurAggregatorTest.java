/*
 * Copyright (C) 2021 The Android Open Source Project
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

import static androidx.test.InstrumentationRegistry.getInstrumentation;

import static junit.framework.TestCase.assertEquals;
import static junit.framework.TestCase.assertFalse;
import static junit.framework.TestCase.assertNotNull;
import static junit.framework.TestCase.assertNull;
import static junit.framework.TestCase.assertTrue;

import android.content.Context;
import android.graphics.RectF;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.graphics.drawable.BackgroundBlurDrawable;
import com.android.internal.graphics.drawable.BackgroundBlurDrawable.Aggregator;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;

@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@RunWith(AndroidJUnit4.class)
@SuppressWarnings("GuardedBy")
public class BlurAggregatorTest {
    private static final int TEST_BLUR_RADIUS = 30;
    private static final int TEST_FRAME_NUMBER = 1;

    private Context mContext;

    private Aggregator mAggregator;
    private BackgroundBlurDrawable mDrawable;

    private ViewRootImpl mViewRoot;

    @Before
    public void setUp() {
        mContext = getInstrumentation().getTargetContext();
        getInstrumentation().runOnMainSync(() -> {
            mViewRoot = new ViewRootImpl(mContext, mContext.getDisplayNoVerify());
        });
        mAggregator = new Aggregator(mViewRoot);
        mDrawable = createTestBackgroundBlurDrawable();
    }

    private BackgroundBlurDrawable createTestBackgroundBlurDrawable() {
        final BackgroundBlurDrawable drawable = mAggregator.createBackgroundBlurDrawable(mContext);
        drawable.setBlurRadius(TEST_BLUR_RADIUS);
        final boolean hasUpdates = mAggregator.hasUpdates();
        mAggregator.updateSnapshotsForRT();
        final BackgroundBlurDrawable[] drawables = mAggregator.getDrawablesSnapshotForRT();
        final BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        mAggregator.getBlurRegionsForFrameLocked(
                TEST_FRAME_NUMBER, drawables, blurRegions, hasUpdates);
        return drawable;
    }

    @Test
    public void testBlurRadiusUpdatePropagatesToRenderThreadIfNeeded() {
        mDrawable.setBlurRadius(TEST_BLUR_RADIUS);
        assertFalse(mAggregator.hasUpdates());

        mDrawable.setBlurRadius(0);
        assertTrue(mAggregator.hasUpdates());
        mAggregator.updateSnapshotsForRT();
        BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(0, blurRegions.length);
        assertFalse(mAggregator.hasUpdates());

        mDrawable.setBlurRadius(TEST_BLUR_RADIUS);
        assertTrue(mAggregator.hasUpdates());
        mAggregator.updateSnapshotsForRT();
        blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);
        assertEquals((float) TEST_BLUR_RADIUS, blurRegions[0].getBlurRadius(), 0.0f);
        assertFalse(mAggregator.hasUpdates());
    }

    @Test
    public void testAlphaUpdatePropagatesToRenderThreadIfNeeded() {
        mDrawable.setAlpha(20);
        assertTrue(mAggregator.hasUpdates());
        mAggregator.updateSnapshotsForRT();
        BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);
        assertEquals(20 / 255f, blurRegions[0].getAlpha(), 0.0f);
        assertFalse(mAggregator.hasUpdates());

        mDrawable.setAlpha(20);
        assertFalse(mAggregator.hasUpdates());

        mDrawable.setAlpha(0);
        assertTrue(mAggregator.hasUpdates());
        mAggregator.updateSnapshotsForRT();
        blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(0, blurRegions.length);
        assertFalse(mAggregator.hasUpdates());
    }

    @Test
    public void testAlphaDrawableHasCorrectValue() {
        mDrawable.setAlpha(20);
        assertEquals(mDrawable.getAlpha(), 20);

        mDrawable.setAlpha(0);
        assertEquals(mDrawable.getAlpha(), 0);

        mDrawable.setAlpha(255);
        assertEquals(mDrawable.getAlpha(), 255);
    }

    @Test
    public void testCornerRadiusUpdatePropagatesToRenderThreadIfNeeded() {
        mDrawable.setCornerRadius(1f, 2f, 3f, 4f);
        assertTrue(mAggregator.hasUpdates());
        mAggregator.updateSnapshotsForRT();
        final BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);
        float[] corners = ((RoundedRectBlurRegion) blurRegions[0]).getCornerRadii();
        assertEquals(1f, corners[0], 0.0f);
        assertEquals(1f, corners[1], 0.0f);
        assertEquals(2f, corners[2], 0.0f);
        assertEquals(2f, corners[3], 0.0f);
        assertEquals(3f, corners[4], 0.0f);
        assertEquals(3f, corners[5], 0.0f);
        assertEquals(4f, corners[6], 0.0f);
        assertEquals(4f, corners[7], 0.0f);
        assertFalse(mAggregator.hasUpdates());
    }

    @Test
    public void testAllDifferentCornerRadiiUpdatePropagatesToRenderThreadIfNeeded() {
        mDrawable.setCornerRadius(1f, 2f, 3f, 4f, 5f, 6f, 7f, 8f);
        assertTrue(mAggregator.hasUpdates());
        mAggregator.updateSnapshotsForRT();
        final BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);
        float[] corners = ((RoundedRectBlurRegion) blurRegions[0]).getCornerRadii();
        assertEquals(1f, corners[0], 0.0f);
        assertEquals(2f, corners[1], 0.0f);
        assertEquals(3f, corners[2], 0.0f);
        assertEquals(4f, corners[3], 0.0f);
        assertEquals(5f, corners[4], 0.0f);
        assertEquals(6f, corners[5], 0.0f);
        assertEquals(7f, corners[6], 0.0f);
        assertEquals(8f, corners[7], 0.0f);
        assertFalse(mAggregator.hasUpdates());
    }

    @Test
    public void testVisibleUpdatePropagatesToRenderThreadIfNeeded() {
        mDrawable.setVisible(false, /* restart= */false);
        assertTrue(mAggregator.hasUpdates());
        mAggregator.updateSnapshotsForRT();
        BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(0, blurRegions.length);
        assertFalse(mAggregator.hasUpdates());

        mDrawable.setVisible(true, /* restart= */ false);
        assertTrue(mAggregator.hasUpdates());
        mAggregator.updateSnapshotsForRT();
        blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);
        assertEquals((float) TEST_BLUR_RADIUS, blurRegions[0].getBlurRadius(), 0.0f);
        assertFalse(mAggregator.hasUpdates());
    }

    @Test
    public void testBlurRegionCopyForRtIsSameIfNoUiUpdates() {
        mDrawable.setBlurRadius(30);
        mAggregator.updateSnapshotsForRT();
        BlurRegion[] blurRegions1 = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions1.length);
        assertEquals(30f, blurRegions1[0].getBlurRadius(), 0.0f);

        mAggregator.updateSnapshotsForRT();
        BlurRegion[] blurRegions2 = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(blurRegions1, blurRegions2);
    }

    @Test
    public void testPositionUpdateAppearsInBlurRegion() {
        BackgroundBlurDrawable[] drawables = mAggregator.getDrawablesSnapshotForRT();
        BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);

        mDrawable.mPositionUpdateListener.positionChanged(TEST_FRAME_NUMBER, 1, 2, 3, 4);
        ArrayList<BlurRegion> blurRegionsForSf = mAggregator.getBlurRegionsForFrameLocked(
                TEST_FRAME_NUMBER, drawables, blurRegions, mAggregator.hasUpdates());
        assertNotNull(blurRegionsForSf);
        assertEquals(new RectF(1, 2, 3, 4),
                ((RoundedRectBlurRegion) blurRegionsForSf.get(0)).getBounds());
    }

    @Test
    public void testNoBlurRegionsDispatchedWhenNoUpdates() {
        final boolean hasUpdates = mAggregator.hasUpdates();
        assertFalse(hasUpdates);
        final BackgroundBlurDrawable[] drawables = mAggregator.getDrawablesSnapshotForRT();
        final BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);

        ArrayList<BlurRegion> blurRegionsForSf = mAggregator.getBlurRegionsForFrameLocked(
                TEST_FRAME_NUMBER, drawables, blurRegions, hasUpdates);
        assertNull(blurRegionsForSf);
    }

    @Test
    public void testNoBlurRegionsDispatchedIfBlurRegionIsEmpty() {
        final boolean hasUpdates = mAggregator.hasUpdates();
        assertFalse(hasUpdates);

        mDrawable.setBlurRadius(10);
        mAggregator.updateSnapshotsForRT();
        final BackgroundBlurDrawable[] drawables = mAggregator.getDrawablesSnapshotForRT();
        final BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);

        ArrayList<BlurRegion> blurRegionsForSf = mAggregator.getBlurRegionsForFrameLocked(
                TEST_FRAME_NUMBER, drawables, blurRegions, hasUpdates);
        assertNull(blurRegionsForSf);
    }

    @Test
    public void testBlurRegionDispatchedIfOnlyDrawableUpdated() {
        mDrawable.mPositionUpdateListener.positionChanged(TEST_FRAME_NUMBER, 1, 2, 3, 4);
        mDrawable.setBlurRadius(50);
        final boolean hasUpdates = mAggregator.hasUpdates();
        assertTrue(hasUpdates);
        mAggregator.updateSnapshotsForRT();
        final BackgroundBlurDrawable[] drawables = mAggregator.getDrawablesSnapshotForRT();
        final BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);

        ArrayList<BlurRegion> blurRegionsForSf = mAggregator.getBlurRegionsForFrameLocked(
                TEST_FRAME_NUMBER, drawables, blurRegions, hasUpdates);
        assertNotNull(blurRegionsForSf);
        assertEquals(1, blurRegionsForSf.size());
        assertEquals(50f, blurRegionsForSf.get(0).getBlurRadius(), 0.0f);
    }

    @Test
    public void testBlurRegionDispatchedIfOnlyPositionUpdated() {
        final boolean hasUpdates = mAggregator.hasUpdates();
        assertFalse(hasUpdates);
        final BackgroundBlurDrawable[] drawables = mAggregator.getDrawablesSnapshotForRT();
        final BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);

        mDrawable.mPositionUpdateListener.positionChanged(TEST_FRAME_NUMBER, 1, 2, 3, 4);
        ArrayList<BlurRegion> blurRegionsForSf = mAggregator.getBlurRegionsForFrameLocked(
                TEST_FRAME_NUMBER, drawables, blurRegions, hasUpdates);
        assertNotNull(blurRegionsForSf);
        assertEquals(1, blurRegionsForSf.size());
        assertEquals((float) TEST_BLUR_RADIUS, blurRegionsForSf.get(0).getBlurRadius(), 0.0f);
        assertEquals(new RectF(1, 2, 3, 4),
                ((RoundedRectBlurRegion) blurRegionsForSf.get(0)).getBounds());
    }

    @Test
    public void testPositionUpdateIsAppliedInNextFrameIfMissed() {
        final boolean hasUpdates = mAggregator.hasUpdates();
        assertFalse(hasUpdates);
        final BackgroundBlurDrawable[] drawables = mAggregator.getDrawablesSnapshotForRT();
        final BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);

        mDrawable.mPositionUpdateListener.positionChanged(TEST_FRAME_NUMBER, 1, 2, 3, 4);
        ArrayList<BlurRegion> blurRegionsForSf = mAggregator.getBlurRegionsForFrameLocked(
                TEST_FRAME_NUMBER + 1, drawables, blurRegions, hasUpdates);
        assertNotNull(blurRegionsForSf);
        assertEquals(1, blurRegionsForSf.size());
        assertEquals((float) TEST_BLUR_RADIUS, blurRegionsForSf.get(0).getBlurRadius(), 0.0f);
        assertEquals(new RectF(1, 2, 3, 4),
                ((RoundedRectBlurRegion) blurRegionsForSf.get(0)).getBounds());
    }

    @Test
    public void testMultipleDrawablesDispatchedToSfIfOneIsUpdated() {
        final BackgroundBlurDrawable drawable2 = createTestBackgroundBlurDrawable();
        drawable2.mPositionUpdateListener.positionChanged(TEST_FRAME_NUMBER, 0, 0, 1, 1);
        drawable2.setBlurRadius(50);
        mDrawable.mPositionUpdateListener.positionChanged(TEST_FRAME_NUMBER, 0, 0, 1, 1);
        final boolean hasUpdates = mAggregator.hasUpdates();
        assertTrue(hasUpdates);
        mAggregator.updateSnapshotsForRT();
        final BackgroundBlurDrawable[] drawables = mAggregator.getDrawablesSnapshotForRT();
        final BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(2, blurRegions.length);

        // Check that an update in one of the drawables triggers a dispatch of all blur regions
        ArrayList<BlurRegion> blurRegionsForSf = mAggregator.getBlurRegionsForFrameLocked(
                TEST_FRAME_NUMBER, drawables, blurRegions, hasUpdates);
        assertNotNull(blurRegionsForSf);
        assertEquals(2, blurRegionsForSf.size());

        // Check that the Aggregator deleted all position updates for frame TEST_FRAME_NUMBER
        blurRegionsForSf = mAggregator.getBlurRegionsForFrameLocked(
                TEST_FRAME_NUMBER + 1, drawables, blurRegions, /* hasUiUpdates= */ false);
        assertNull(blurRegionsForSf);

        // Check that a position update triggers a dispatch of all blur regions
        drawable2.mPositionUpdateListener.positionChanged(TEST_FRAME_NUMBER + 1, 1, 2, 3, 4);
        blurRegionsForSf = mAggregator.getBlurRegionsForFrameLocked(
                TEST_FRAME_NUMBER + 1, drawables, blurRegions, hasUpdates);
        assertNotNull(blurRegionsForSf);
        assertEquals(2, blurRegionsForSf.size());
    }

    @Test
    public void testUiThreadUpdatesDoNotChangeStateOnRenderThread() {
        // Updates for frame N
        mDrawable.setBlurRadius(50);
        mDrawable.setCornerRadius(1, 2, 3, 4);
        mDrawable.setAlpha(20);

        mAggregator.updateSnapshotsForRT();
        final BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();
        assertEquals(1, blurRegions.length);
        assertEquals(50f, blurRegions[0].getBlurRadius(), 0.0f);
        assertEquals(20 / 255f, blurRegions[0].getAlpha(), 0.0f);
        float[] corners = ((RoundedRectBlurRegion) blurRegions[0]).getCornerRadii();
        assertEquals(1f, corners[0], 0.0f);
        assertEquals(1f, corners[1], 0.0f);
        assertEquals(2f, corners[2], 0.0f);
        assertEquals(2f, corners[3], 0.0f);
        assertEquals(3f, corners[4], 0.0f);
        assertEquals(3f, corners[5], 0.0f);
        assertEquals(4f, corners[6], 0.0f);
        assertEquals(4f, corners[7], 0.0f);

        // Updates for frame N+1
        mDrawable.setBlurRadius(60);
        mDrawable.setCornerRadius(10, 20, 30, 40);
        mDrawable.setAlpha(40);

        mAggregator.updateSnapshotsForRT();

        // Assert state for frame N is untouched
        assertEquals(50f, blurRegions[0].getBlurRadius(), 0.0f);
        assertEquals(20 / 255f, blurRegions[0].getAlpha(), 0.0f);
        corners = ((RoundedRectBlurRegion) blurRegions[0]).getCornerRadii();
        assertEquals(1f, corners[0], 0.0f);
        assertEquals(1f, corners[1], 0.0f);
        assertEquals(2f, corners[2], 0.0f);
        assertEquals(2f, corners[3], 0.0f);
        assertEquals(3f, corners[4], 0.0f);
        assertEquals(3f, corners[5], 0.0f);
        assertEquals(4f, corners[6], 0.0f);
        assertEquals(4f, corners[7], 0.0f);
    }

    @Test
    public void testPositionUpdatesForFutureFramesAreNotAppliedForCurrentFrame() {
        final BackgroundBlurDrawable[] drawables = mAggregator.getDrawablesSnapshotForRT();
        final BlurRegion[] blurRegions = mAggregator.getBlurRegionsCopyForRT();

        mDrawable.mPositionUpdateListener.positionChanged(TEST_FRAME_NUMBER, 1, 2, 3, 4);
        mDrawable.mPositionUpdateListener.positionChanged(TEST_FRAME_NUMBER + 1, 5, 6, 7, 8);

        final ArrayList<BlurRegion> blurRegionsForSf = mAggregator.getBlurRegionsForFrameLocked(
                TEST_FRAME_NUMBER, drawables, blurRegions, /* hasUiUpdates= */ false);
        assertNotNull(blurRegionsForSf);
        assertEquals(1, blurRegionsForSf.size());
        // Assert state for first frame is not affected by update for second frame
        assertEquals((float) TEST_BLUR_RADIUS, blurRegionsForSf.get(0).getBlurRadius(), 0.0f);
        assertEquals(new RectF(1, 2, 3, 4),
                ((RoundedRectBlurRegion) blurRegionsForSf.get(0)).getBounds());

        final ArrayList<BlurRegion> blurRegionsForSfForNextFrame =
                mAggregator.getBlurRegionsForFrameLocked(
                        TEST_FRAME_NUMBER + 1, drawables, blurRegions, /* hasUiUpdates= */ false);
        assertNotNull(blurRegionsForSfForNextFrame);
        assertEquals(1, blurRegionsForSfForNextFrame.size());
        // Assert second frame updates are applied normally
        assertEquals((float) TEST_BLUR_RADIUS,
                blurRegionsForSfForNextFrame.get(0).getBlurRadius(), 0.0f);
    }
}
