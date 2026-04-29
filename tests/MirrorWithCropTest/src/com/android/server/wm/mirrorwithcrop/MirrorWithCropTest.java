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

package com.android.server.wm.mirrorwithcrop;

import static android.server.wm.CtsWindowInfoUtils.waitForStableWindowGeometry;
import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.GraphicBuffer;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.DataSpace;
import android.hardware.HardwareBuffer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.SetFlagsRule;
import android.server.wm.BuildUtils;
import android.util.Log;
import android.view.PointerIcon;
import android.view.SurfaceControl;
import android.view.cts.surfacevalidator.BitmapPixelChecker;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import android.graphics.PorterDuff;
import android.util.Base64;
import java.io.ByteArrayOutputStream;

import org.junit.rules.TestWatcher;
import org.junit.runner.Description;

import androidx.annotation.Nullable;
import androidx.test.filters.SmallTest;
import androidx.test.rule.ActivityTestRule;

import com.android.graphics.surfaceflinger.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestName;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Build/Install/Run: atest MirrorWithCropTest */
@SmallTest
@Presubmit
public class MirrorWithCropTest {
    private static final String TAG = "MirrorWithCropTest";
    private static final long WAIT_TIME_S = 5L * BuildUtils.HW_TIMEOUT_MULTIPLIER;
    private static final int BUFFER_WIDTH = 200;
    private static final int BUFFER_HEIGHT = 200;

    private static final long REMOVAL_TIMEOUT_MS = 3000;
    private static final long TIMEOUT_INTERVAL_MS = 200;

    private final Instrumentation mInstrumentation = getInstrumentation();

    @Rule public TestName mTestName = new TestName();

    @Rule
    public ActivityTestRule<MirrorActivity> mActivityRule =
            new ActivityTestRule<>(MirrorActivity.class);

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public TestWatcher mTestWatcher =
            new TestWatcher() {
                @Override
                protected void succeeded(Description description) {
                    drawStatusOnWindow("PASS", android.graphics.Color.GREEN);
                }

                @Override
                protected void failed(Throwable e, Description description) {
                    drawStatusOnWindow("FAIL", android.graphics.Color.RED);
                }
            };

    private MirrorActivity mActivity;

    @Before
    public void setup() {
        mActivity = mActivityRule.getActivity();
        mInstrumentation.waitForIdleSync();

        mActivity.runOnUiThread(
                () -> {
                    TextView tv = new TextView(mActivity);
                    tv.setText(mTestName.getMethodName());
                    tv.setTextColor(android.graphics.Color.WHITE);
                    tv.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                    tv.setTextSize(20);
                    mActivity
                            .getWindow()
                            .addContentView(
                                    tv,
                                    new FrameLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.WRAP_CONTENT));
                });
        mInstrumentation.waitForIdleSync();
    }

    @After
    public void tearDown() {
        waitUntilActivityRemoved(mActivity);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_basic() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setBLASTLayer().build();
        drawQuadPattern(sourceSC, BUFFER_WIDTH, BUFFER_HEIGHT);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();
        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));
        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 150, 150)
                .setWindowCrop(cropSC, 100, 100);
        applyAndWait(t);

        drawCropBorder(cropSC, 100, 100);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(0, 0, 100, 100), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 50, 50), Color.RED);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 0, 100, 50), Color.BLUE);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 50, 50, 100), Color.YELLOW);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 50, 100, 100), Color.CYAN);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_scale() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setBLASTLayer().build();
        drawQuadPattern(sourceSC, BUFFER_WIDTH, BUFFER_HEIGHT);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 175, 175)
                .setWindowCrop(cropSC, 50, 50)
                .setMatrix(cropSC, 2.0f, 0, 0, 2.0f);
        applyAndWait(t);

        drawCropBorder(cropSC, 50, 50);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(0, 0, 100, 100), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 25, 25), Color.RED);
                        verifyMirrorRegionColor(screenshot, new Rect(25, 0, 50, 25), Color.BLUE);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 25, 25, 50), Color.YELLOW);
                        verifyMirrorRegionColor(screenshot, new Rect(25, 25, 50, 50), Color.CYAN);
                        verifyMirrorBackgroundColor(
                                screenshot,
                                new Rect(0, 0, 100, 100),
                                new Rect(0, 0, 75, 75),
                                Color.GREEN);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_stopAt() throws Exception {
        SurfaceControl parentSC =
                new SurfaceControl.Builder().setName("ParentSurface").setContainerLayer().build();
        SurfaceControl child1SC =
                new SurfaceControl.Builder()
                        .setName("Child1Surface")
                        .setBLASTLayer()
                        .setParent(parentSC)
                        .build();
        SurfaceControl child2SC =
                new SurfaceControl.Builder()
                        .setName("Child2Surface")
                        .setBLASTLayer()
                        .setParent(parentSC)
                        .build();

        fillSurface(child1SC, Color.RED, BUFFER_WIDTH, BUFFER_HEIGHT);
        fillSurface(child2SC, Color.BLUE, BUFFER_WIDTH, BUFFER_HEIGHT);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(parentSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(parentSC)
                .show(child1SC)
                .show(child2SC)
                .show(cropSC)
                .setLayer(child1SC, 1)
                .setLayer(child2SC, 2)
                .setPosition(parentSC, 100, 100)
                .setPosition(cropSC, 100, 100)
                .setWindowCrop(cropSC, BUFFER_WIDTH, BUFFER_HEIGHT)
                .apply();

        drawCropBorder(cropSC, BUFFER_WIDTH, BUFFER_HEIGHT);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(parentSC, child2SC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot =
                captureMirrorOnWindow(
                        mirrorSC, new Rect(0, 0, BUFFER_WIDTH, BUFFER_HEIGHT), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(
                                screenshot, new Rect(0, 0, BUFFER_WIDTH, BUFFER_HEIGHT), Color.RED);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_rotatedCrop() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setBLASTLayer().build();
        drawQuadPattern(sourceSC, BUFFER_WIDTH, BUFFER_HEIGHT);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        // Rotate 90 degrees.
        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 100, 200)
                .setMatrix(cropSC, 0, -1.0f, 1.0f, 0)
                .setWindowCrop(cropSC, 100, 100);
        applyAndWait(t);

        drawCropBorder(cropSC, 100, 100);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(0, 0, 100, 100), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorBackgroundColor(
                                screenshot,
                                new Rect(0, 0, 100, 100),
                                new Rect(50, 50, 100, 100),
                                Color.GREEN);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 50, 100, 100), Color.RED);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_pointerMirror() throws Exception {
        // 1. Create a source surface (the crop)
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setBLASTLayer().build();
        fillSurface(sourceSC, Color.RED, BUFFER_WIDTH, BUFFER_HEIGHT);

        // 2. Create a pointer layer (the mirror root)
        SurfaceControl pointerSC =
                new SurfaceControl.Builder().setName("PointerLayer").setBLASTLayer().build();
        fillSurface(pointerSC, Color.BLUE, 10, 10);

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(pointerSC));

        t.show(sourceSC)
                .show(pointerSC)
                .setPosition(sourceSC, 150, 150)
                .setWindowCrop(sourceSC, BUFFER_WIDTH, BUFFER_HEIGHT)
                .setPosition(pointerSC, 155, 155)
                .apply();

        drawCropBorder(sourceSC, BUFFER_WIDTH, BUFFER_HEIGHT);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        // 3. Mirror pointerSC cropped by sourceSC
        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(pointerSC, sourceSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(5, 5, 15, 15), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 10, 10), Color.BLUE);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_outOfBounds() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setBLASTLayer().build();
        drawQuadPattern(sourceSC, BUFFER_WIDTH, BUFFER_HEIGHT);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 350, 350)
                .setWindowCrop(cropSC, 50, 50);
        applyAndWait(t);

        drawCropBorder(cropSC, 50, 50);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(250, 250, 300, 300), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 50, 50), Color.GRAY);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_partialTop() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setBLASTLayer().build();
        drawQuadPattern(sourceSC, BUFFER_WIDTH, BUFFER_HEIGHT);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 150, 125)
                .setWindowCrop(cropSC, 100, 50);
        applyAndWait(t);

        drawCropBorder(cropSC, 100, 50);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(0, 0, 100, 50), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 50, 25), Color.GREEN);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 0, 100, 25), Color.GREEN);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 25, 50, 50), Color.RED);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 25, 100, 50), Color.BLUE);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_partialBottom() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setBLASTLayer().build();
        drawQuadPattern(sourceSC, BUFFER_WIDTH, BUFFER_HEIGHT);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 150, 225)
                .setWindowCrop(cropSC, 100, 50);
        applyAndWait(t);

        drawCropBorder(cropSC, 100, 50);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(0, 0, 100, 50), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 50, 25), Color.YELLOW);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 0, 100, 25), Color.CYAN);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 25, 50, 50), Color.GREEN);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 25, 100, 50), Color.GREEN);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_partialLeft() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setBLASTLayer().build();
        drawQuadPattern(sourceSC, BUFFER_WIDTH, BUFFER_HEIGHT);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 125, 150)
                .setWindowCrop(cropSC, 50, 100);
        applyAndWait(t);

        drawCropBorder(cropSC, 50, 100);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(0, 0, 50, 100), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 25, 50), Color.GREEN);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 50, 25, 100), Color.GREEN);
                        verifyMirrorRegionColor(screenshot, new Rect(25, 0, 50, 50), Color.RED);
                        verifyMirrorRegionColor(
                                screenshot, new Rect(25, 50, 50, 100), Color.YELLOW);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_moveSource() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setBLASTLayer().build();
        drawQuadPattern(sourceSC, BUFFER_WIDTH, BUFFER_HEIGHT);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 150, 150)
                .setPosition(cropSC, 200, 200)
                .setWindowCrop(cropSC, 100, 100);
        applyAndWait(t);

        drawCropBorder(cropSC, 100, 100);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(0, 0, 100, 100), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 50, 50), Color.RED);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 0, 100, 50), Color.BLUE);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 50, 50, 100), Color.YELLOW);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 50, 100, 100), Color.CYAN);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_moveCrop() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setBLASTLayer().build();
        drawQuadPattern(sourceSC, BUFFER_WIDTH, BUFFER_HEIGHT);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 200, 200)
                .setWindowCrop(cropSC, 100, 100);
        applyAndWait(t);

        drawCropBorder(cropSC, 100, 100);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(0, 0, 100, 100), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 50, 50), Color.CYAN);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 0, 100, 50), Color.GREEN);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 50, 50, 100), Color.GREEN);
                        verifyMirrorRegionColor(
                                screenshot, new Rect(50, 50, 100, 100), Color.GREEN);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_fullscreen_basic() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setContainerLayer().build();

        createQuadLayers(sourceSC);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 100, 100)
                .setWindowCrop(cropSC, 100, 100);
        applyAndWait(t);

        drawCropBorder(cropSC, 100, 100);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(0, 0, 100, 100), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 50, 50), Color.RED);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 0, 100, 50), Color.BLUE);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 50, 50, 100), Color.YELLOW);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 50, 100, 100), Color.CYAN);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_fullscreen_outOfBounds() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setContainerLayer().build();
        createQuadLayers(sourceSC);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 100, 100)
                .setWindowCrop(cropSC, 100, 100);
        applyAndWait(t);

        drawCropBorder(cropSC, 100, 100);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(200, 200, 300, 300), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 100, 100), Color.GRAY);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_fullscreen_partialTop() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setContainerLayer().build();
        createQuadLayers(sourceSC);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 100, 75)
                .setWindowCrop(cropSC, 100, 50);
        applyAndWait(t);

        drawCropBorder(cropSC, 100, 50);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(0, 0, 100, 50), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 100, 25), Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 25, 50, 50), Color.RED);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 25, 100, 50), Color.BLUE);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorWithCrop_fullscreen_rotated() throws Exception {
        SurfaceControl sourceSC =
                new SurfaceControl.Builder().setName("SourceSurface").setContainerLayer().build();
        createQuadLayers(sourceSC);

        SurfaceControl cropSC =
                new SurfaceControl.Builder().setName("CropSurface").setBLASTLayer().build();

        SurfaceControl.Transaction t = mActivity.addChildSc(sourceSC);
        t.merge(mActivity.addChildSc(cropSC));

        t.show(sourceSC)
                .show(cropSC)
                .setPosition(sourceSC, 100, 100)
                .setPosition(cropSC, 100, 200)
                .setMatrix(cropSC, 0, -1.0f, 1.0f, 0)
                .setWindowCrop(cropSC, 100, 100);
        applyAndWait(t);

        drawCropBorder(cropSC, 100, 100);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        SurfaceControl mirrorSC = SurfaceControl.mirrorWithCrop(sourceSC, cropSC);
        assertTrue(mirrorSC.isValid());

        Bitmap screenshot = captureMirrorOnWindow(mirrorSC, new Rect(0, 0, 100, 100), 400, 200);
        try {
            verifyAndSave(
                    screenshot,
                    mTestName.getMethodName(),
                    () -> {
                        verifyBorderColor(screenshot, 20, Color.GRAY);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 0, 50, 50), Color.RED);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 0, 100, 50), Color.BLUE);
                        verifyMirrorRegionColor(screenshot, new Rect(0, 50, 50, 100), Color.YELLOW);
                        verifyMirrorRegionColor(screenshot, new Rect(50, 50, 100, 100), Color.CYAN);
                    });
        } finally {
            screenshot.recycle();
        }
    }

    private Bitmap captureMirrorOnWindow(
            SurfaceControl mirrorSC, Rect cropRect, int mirrorX, int mirrorY) throws Exception {
        SurfaceControl.Transaction t = mActivity.addChildSc(mirrorSC);
        t.show(mirrorSC)
                .setPosition(mirrorSC, mirrorX, mirrorY)
                .setLayer(mirrorSC, Integer.MAX_VALUE); // Ensure on top
        applyAndWait(t);

        mInstrumentation.waitForIdleSync();
        assertTrue(
                "Failed to wait for stable geometry",
                waitForStableWindowGeometry(Duration.ofSeconds(WAIT_TIME_S)));

        int margin = 20;
        Rect captureRect =
                new Rect(
                        mirrorX + cropRect.left - margin,
                        mirrorY + cropRect.top - margin,
                        mirrorX + cropRect.right + margin,
                        mirrorY + cropRect.bottom + margin);

        Bitmap screenshot = captureWindowScreenshot(captureRect);

        // Create visualizer border AFTER capture around CONTENT area
        SurfaceControl visualizerSC =
                new SurfaceControl.Builder().setName("VisualizerBorder").setBLASTLayer().build();

        Rect contentRect =
                new Rect(
                        mirrorX + cropRect.left, mirrorY + cropRect.top,
                        mirrorX + cropRect.right, mirrorY + cropRect.bottom);
        int w = contentRect.width();
        int h = contentRect.height();

        drawCropBorder(visualizerSC, w, h);

        SurfaceControl.Transaction t2 = mActivity.addChildSc(visualizerSC);
        t2.show(visualizerSC)
                .setPosition(visualizerSC, contentRect.left, contentRect.top)
                .setLayer(visualizerSC, Integer.MAX_VALUE); // On top of mirror
        applyAndWait(t2);

        return screenshot;
    }

    private void fillSurface(SurfaceControl sc, int color, int width, int height)
            throws InterruptedException {
        GraphicBuffer buffer =
                GraphicBuffer.create(
                        width,
                        height,
                        PixelFormat.RGBA_8888,
                        GraphicBuffer.USAGE_HW_TEXTURE
                                | GraphicBuffer.USAGE_HW_COMPOSER
                                | GraphicBuffer.USAGE_SW_WRITE_RARELY);

        Canvas canvas = buffer.lockCanvas();
        canvas.drawColor(color);
        buffer.unlockCanvasAndPost(canvas);

        CountDownLatch countDownLatch = new CountDownLatch(1);
        SurfaceControl.Transaction t = new SurfaceControl.Transaction();
        t.setBuffer(sc, HardwareBuffer.createFromGraphicBuffer(buffer))
                .setDataSpace(sc, DataSpace.DATASPACE_SRGB)
                .addTransactionCommittedListener(Runnable::run, countDownLatch::countDown)
                .apply();
        assertTrue(
                "Failed to wait for transaction to get committed",
                countDownLatch.await(WAIT_TIME_S, TimeUnit.SECONDS));
    }

    private void drawCropBorder(SurfaceControl sc, int width, int height)
            throws InterruptedException {
        int borderWidth = 3;
        int hotPink = 0xFFFF69B4;

        GraphicBuffer buffer =
                GraphicBuffer.create(
                        width,
                        height,
                        PixelFormat.RGBA_8888,
                        GraphicBuffer.USAGE_HW_TEXTURE
                                | GraphicBuffer.USAGE_HW_COMPOSER
                                | GraphicBuffer.USAGE_SW_WRITE_RARELY);

        Canvas canvas = buffer.lockCanvas();
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR);

        Paint paint = new Paint();
        paint.setColor(hotPink);
        paint.setStyle(Paint.Style.FILL);

        // Draw 4 borders
        canvas.drawRect(0, 0, width, borderWidth, paint); // Top
        canvas.drawRect(0, height - borderWidth, width, height, paint); // Bottom
        canvas.drawRect(0, borderWidth, borderWidth, height - borderWidth, paint); // Left
        canvas.drawRect(
                width - borderWidth, borderWidth, width, height - borderWidth, paint); // Right

        buffer.unlockCanvasAndPost(canvas);

        CountDownLatch countDownLatch = new CountDownLatch(1);
        SurfaceControl.Transaction t = new SurfaceControl.Transaction();
        t.setBuffer(sc, HardwareBuffer.createFromGraphicBuffer(buffer))
                .setDataSpace(sc, DataSpace.DATASPACE_SRGB)
                .addTransactionCommittedListener(Runnable::run, countDownLatch::countDown)
                .apply();
        assertTrue(
                "Failed to wait for transaction to get committed",
                countDownLatch.await(WAIT_TIME_S, TimeUnit.SECONDS));
    }

    // Draws a quad pattern of the given dimensions onto the SurfaceControl.
    private void drawQuadPattern(SurfaceControl sc, int width, int height)
            throws InterruptedException {
        /*
         For reference, this is the pattern that will be drawn:

              A +-----------------------------+ B
                |                             |
                |           Green             |
                |                             |
                |  E          F          G    |
                |   +---------+---------+     |
                |   |         |         |     |
                |   |         |         |     |
                |   |  Red    |  Blue   |     |
                |   |         |         |     |
                | H +---------I---------+ J   |
                |   |         |         |     |
                |   |         |         |     |
                |   | Yellow  |  Cyan   |     |
                |   |         |         |     |
                |   +---------+---------+     |
                | K           L           M   |
                |                             |
                |                             |
                |                             |
                +-----------------------------+
              C                                 D

        A = (0,     0)
        B = (width, 0)

        C = (0,     height)
        D = (width, height)

        E = (cx - size, cy - size)
        F = (cx,        cy - size)
        G = (cx + size, cy - size)

        H = (cx - size, cy)
        I = (cx,        cy)
        J = (cx + size, cy)

        K = (cx - size, cy + size)
        L = (cx,        cy + size)
        M = (cx + size, cy + size)
        */
        GraphicBuffer buffer =
                GraphicBuffer.create(
                        width,
                        height,
                        PixelFormat.RGBA_8888,
                        GraphicBuffer.USAGE_HW_TEXTURE
                                | GraphicBuffer.USAGE_HW_COMPOSER
                                | GraphicBuffer.USAGE_SW_WRITE_RARELY);

        Canvas canvas = buffer.lockCanvas();
        canvas.drawColor(Color.GREEN); // Background

        int cx = width / 2;
        int cy = height / 2;
        int size = 50; // half size of the quad square

        canvas.drawRect(cx - size, cy - size, cx, cy, createPaint(Color.RED));
        canvas.drawRect(cx, cy - size, cx + size, cy, createPaint(Color.BLUE));
        canvas.drawRect(cx - size, cy, cx, cy + size, createPaint(Color.YELLOW));
        canvas.drawRect(cx, cy, cx + size, cy + size, createPaint(Color.CYAN));

        buffer.unlockCanvasAndPost(canvas);

        CountDownLatch countDownLatch = new CountDownLatch(1);
        SurfaceControl.Transaction t = new SurfaceControl.Transaction();
        t.setBuffer(sc, HardwareBuffer.createFromGraphicBuffer(buffer))
                .setDataSpace(sc, DataSpace.DATASPACE_SRGB)
                .addTransactionCommittedListener(Runnable::run, countDownLatch::countDown)
                .apply();
        assertTrue(
                "Failed to wait for transaction to get committed",
                countDownLatch.await(WAIT_TIME_S, TimeUnit.SECONDS));
    }

    private Paint createPaint(int color) {
        Paint paint = new Paint();
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        return paint;
    }

    // Creates the same pattern as in drawQuadPattern, but with separate layers for each color.
    private void createQuadLayers(SurfaceControl parent) throws InterruptedException {
        SurfaceControl red =
                new SurfaceControl.Builder()
                        .setName("Red")
                        .setColorLayer()
                        .setParent(parent)
                        .build();
        SurfaceControl blue =
                new SurfaceControl.Builder()
                        .setName("Blue")
                        .setColorLayer()
                        .setParent(parent)
                        .build();
        SurfaceControl yellow =
                new SurfaceControl.Builder()
                        .setName("Yellow")
                        .setColorLayer()
                        .setParent(parent)
                        .build();
        SurfaceControl cyan =
                new SurfaceControl.Builder()
                        .setName("Cyan")
                        .setColorLayer()
                        .setParent(parent)
                        .build();

        SurfaceControl.Transaction t = new SurfaceControl.Transaction();
        t.show(red)
                .show(blue)
                .show(yellow)
                .show(cyan)
                .setColor(red, new float[] {1.0f, 0.0f, 0.0f})
                .setColor(blue, new float[] {0.0f, 0.0f, 1.0f})
                .setColor(yellow, new float[] {1.0f, 1.0f, 0.0f})
                .setColor(cyan, new float[] {0.0f, 1.0f, 1.0f})
                .setWindowCrop(red, new Rect(0, 0, 50, 50))
                .setWindowCrop(blue, new Rect(50, 0, 100, 50))
                .setWindowCrop(yellow, new Rect(0, 50, 50, 100))
                .setWindowCrop(cyan, new Rect(50, 50, 100, 100));
        applyAndWait(t);
    }

    private void verifyRegionColor(Bitmap bitmap, Rect region, int color) {
        BitmapPixelChecker bitmapPixelChecker = new BitmapPixelChecker(color);
        int numMatchingPixels = bitmapPixelChecker.getNumMatchingPixels(bitmap, region);
        int sizeOfRegion = region.width() * region.height();

        if (sizeOfRegion != numMatchingPixels) {
            for (int x = region.left; x < region.right; x++) {
                for (int y = region.top; y < region.bottom; y++) {
                    int c = bitmap.getPixel(x, y);
                    if (c != color) {
                        Log.e(
                                TAG,
                                "Pixel at ("
                                        + x
                                        + ","
                                        + y
                                        + ") is "
                                        + Integer.toHexString(c)
                                        + " expected "
                                        + Integer.toHexString(color));
                        break;
                    }
                }
            }
        }

        assertEquals("Region " + region + " color mismatch", sizeOfRegion, numMatchingPixels);
    }

    private void verifyMirrorRegionColor(Bitmap bitmap, Rect region, int color) {
        int margin = 20;
        Rect offsetRegion =
                new Rect(
                        region.left + margin,
                        region.top + margin,
                        region.right + margin - 1,
                        region.bottom + margin - 1);
        verifyRegionColor(bitmap, offsetRegion, color);
    }

    private void verifyMirrorBackgroundColor(
            Bitmap bitmap, Rect expectationArea, Rect excludedRegion, int color) {
        int margin = 20;
        Rect e =
                new Rect(
                        expectationArea.left + margin, expectationArea.top + margin,
                        expectationArea.right + margin, expectationArea.bottom + margin);
        Rect x =
                new Rect(
                        excludedRegion.left + margin, excludedRegion.top + margin,
                        excludedRegion.right + margin, excludedRegion.bottom + margin);

        // Top region
        verifyRegionColor(
                bitmap, new Rect(e.left, e.top, e.right, Math.min(e.bottom, x.top)), color);
        // Bottom region
        verifyRegionColor(
                bitmap, new Rect(e.left, Math.max(e.top, x.bottom), e.right, e.bottom), color);
        // Left region
        verifyRegionColor(
                bitmap,
                new Rect(
                        e.left,
                        Math.max(e.top, x.top),
                        Math.min(e.right, x.left),
                        Math.min(e.bottom, x.bottom)),
                color);
        // Right region
        verifyRegionColor(
                bitmap,
                new Rect(
                        Math.max(e.left, x.right),
                        Math.max(e.top, x.top),
                        e.right,
                        Math.min(e.bottom, x.bottom)),
                color);
    }

    private void verifyBorderColor(Bitmap bitmap, int margin, int color) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();

        // Top border
        verifyRegionColor(bitmap, new Rect(0, 0, width, margin - 1), color);
        // Bottom border
        verifyRegionColor(bitmap, new Rect(0, height - margin + 1, width, height), color);
        // Left border
        verifyRegionColor(bitmap, new Rect(0, margin + 1, margin - 1, height - margin - 1), color);
        // Right border
        verifyRegionColor(
                bitmap,
                new Rect(width - margin + 1, margin + 1, width, height - margin - 1),
                color);
    }

    private void saveBitmapToLog(Bitmap bitmap, String name) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            String base64 = Base64.encodeToString(out.toByteArray(), Base64.DEFAULT);
            int chunkSize = 3000;
            for (int i = 0; i < base64.length(); i += chunkSize) {
                Log.d(
                        TAG,
                        "BITMAP_"
                                + name
                                + "_"
                                + i
                                + ": "
                                + base64.substring(i, Math.min(base64.length(), i + chunkSize)));
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to log bitmap", e);
        }
    }

    private void verifyAndSave(Bitmap bitmap, String name, Runnable verifyRunnable) {
        try {
            verifyRunnable.run();
        } catch (AssertionError e) {
            drawStatusOnWindow("FAIL", android.graphics.Color.RED);

            CountDownLatch latch = new CountDownLatch(1);
            mActivity.runOnUiThread(latch::countDown);
            try {
                latch.await(500, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ie) {
                // ignore
            }

            saveBitmapToLog(bitmap, name);
            throw e;
        }
    }

    private void drawStatusOnWindow(String text, int color) {
        if (mActivity == null) return;
        mActivity.runOnUiThread(
                () -> {
                    TextView tv = new TextView(mActivity);
                    tv.setText(text);
                    tv.setTextColor(color);
                    tv.setTextSize(100);
                    tv.setGravity(Gravity.CENTER);
                    mActivity
                            .getWindow()
                            .addContentView(
                                    tv,
                                    new FrameLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT));
                });
    }

    private void applyAndWait(SurfaceControl.Transaction t) throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        t.addTransactionCommittedListener(Runnable::run, latch::countDown).apply();
        assertTrue(
                "Failed to wait for transaction committed",
                latch.await(WAIT_TIME_S, TimeUnit.SECONDS));
    }

    private Bitmap captureWindowScreenshot(Rect bounds) throws Exception {
        mInstrumentation.getUiAutomation().adoptShellPermissionIdentity();
        try {
            Bitmap screenshot = mInstrumentation.getUiAutomation().takeScreenshot();
            assertNotNull("Screenshot is null", screenshot);

            int[] loc = new int[2];
            CountDownLatch latch = new CountDownLatch(1);
            mActivity.runOnUiThread(
                    () -> {
                        mActivity.getWindow().getDecorView().getLocationOnScreen(loc);
                        latch.countDown();
                    });
            assertTrue(
                    "Failed to get location on screen", latch.await(WAIT_TIME_S, TimeUnit.SECONDS));

            int x = loc[0] + bounds.left;
            int y = loc[1] + bounds.top;

            Log.d(TAG, "Activity location on screen: " + loc[0] + ", " + loc[1]);
            Log.d(
                    TAG,
                    "Cropping screenshot at: "
                            + x
                            + ", "
                            + y
                            + " size: "
                            + bounds.width()
                            + "x"
                            + bounds.height());

            Bitmap cropped = Bitmap.createBitmap(screenshot, x, y, bounds.width(), bounds.height());
            if (cropped != screenshot) {
                screenshot.recycle();
            }
            return cropped;
        } finally {
            mInstrumentation.getUiAutomation().dropShellPermissionIdentity();
        }
    }

    private void waitUntilActivityRemoved(Activity activity) {
        if (!activity.isFinishing()) {
            activity.finish();
        }
        final String classPattern = activity.getComponentName().flattenToShortString();
        final long startTime = SystemClock.uptimeMillis();
        while (SystemClock.uptimeMillis() - startTime <= REMOVAL_TIMEOUT_MS) {
            SystemClock.sleep(TIMEOUT_INTERVAL_MS);
            String windowTokenDump = "";
            android.os.ParcelFileDescriptor pfd =
                    mInstrumentation.getUiAutomation().executeShellCommand("dumpsys window tokens");
            try (java.io.BufferedReader reader =
                    new java.io.BufferedReader(
                            new java.io.InputStreamReader(
                                    new android.os.ParcelFileDescriptor.AutoCloseInputStream(
                                            pfd)))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append("\n");
                }
                windowTokenDump = sb.toString();
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
            if (!windowTokenDump.contains(classPattern)) {
                return;
            }
        }
        Log.i(TAG, "Removal timeout of " + classPattern);
    }

    public static class MirrorActivity extends Activity {
        private static final long WAIT_TIMEOUT_S = 5;
        private final Handler mHandler = new Handler(Looper.getMainLooper());
        private final CountDownLatch mAttachedLatch = new CountDownLatch(1);

        @Override
        protected void onCreate(@Nullable Bundle savedInstanceState) {
            setTheme(android.R.style.Theme_NoTitleBar_Fullscreen);
            super.onCreate(savedInstanceState);
            getWindow()
                    .getDecorView()
                    .setPointerIcon(PointerIcon.getSystemIcon(this, PointerIcon.TYPE_NULL));
            getWindow().setBackgroundDrawable(new ColorDrawable(Color.GRAY));
        }

        @Override
        public void onAttachedToWindow() {
            super.onAttachedToWindow();
            mAttachedLatch.countDown();
        }

        SurfaceControl.Transaction addChildSc(SurfaceControl surfaceControl)
                throws InterruptedException {
            assertTrue(
                    "Failed to wait for onAttachedToWindow",
                    mAttachedLatch.await(WAIT_TIMEOUT_S, TimeUnit.SECONDS));
            SurfaceControl.Transaction t = new SurfaceControl.Transaction();
            CountDownLatch countDownLatch = new CountDownLatch(1);
            mHandler.post(
                    () -> {
                        t.merge(
                                getWindow()
                                        .getRootSurfaceControl()
                                        .buildReparentTransaction(surfaceControl));
                        countDownLatch.countDown();
                    });

            countDownLatch.await(WAIT_TIMEOUT_S, TimeUnit.SECONDS);
            return t;
        }
    }
}