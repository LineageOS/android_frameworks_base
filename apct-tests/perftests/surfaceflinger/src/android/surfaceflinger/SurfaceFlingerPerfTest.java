/*
 * Copyright (C) 2022 The Android Open Source Project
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

package android.surfaceflinger;

import static android.provider.Settings.Secure.IMMERSIVE_MODE_CONFIRMATIONS;
import static android.server.wm.CtsWindowInfoUtils.waitForWindowOnTop;

import static org.junit.Assume.assumeTrue;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.util.ArrayMap;
import android.util.Log;
import android.view.Choreographer;
import android.view.SurfaceControl;
import android.view.SurfaceHolder;

import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;
import androidx.test.uiautomator.UiDevice;

import com.android.compatibility.common.util.SystemUtil;
import com.android.helpers.SimpleperfHelper;

import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.RuleChain;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongConsumer;

@LargeTest
@RunWith(AndroidJUnit4.class)
public class SurfaceFlingerPerfTest {
    private static final String TAG = "SurfaceFlingerPerfTest";
    private final ActivityScenarioRule<SurfaceFlingerTestActivity> mActivityRule =
            new ActivityScenarioRule<>(SurfaceFlingerTestActivity.class);
    private SurfaceFlingerTestActivity mActivity;
    private static final int BUFFER_COUNT = 5;
    private static final int MAX_BUFFERS = 10;
    private static final int MAX_POSITION = 10;
    private static final float MAX_SCALE = 2.0f;
    private int mIterations = 7;
    private int mProfilingDurationMs = 5000;
    private double mCvThreshold = 0.01;
    // Capture Perfetto trace for each simpleperf run
    private boolean mCapturePerfettoPerRun = false;
    private static final String OUTPUT_DIR = "/data/local/tmp/SurfaceFlingerPerfTests";
    private static final double ONE_MILLION = 1_000_000.0;


    private final SurfaceControl.Transaction mTransaction = new SurfaceControl.Transaction();

    @Rule
    public final RuleChain mAllRules = RuleChain
            .outerRule(mActivityRule);

    private SimpleperfHelper mSimpleperfHelper = new SimpleperfHelper();
    private static String sImmersiveModeConfirmationValue;

    @BeforeClass
    public static void suiteSetup() {
        SystemUtil.runWithShellPermissionIdentity(() -> {
            // hide immersive mode confirmation dialog
            final ContentResolver resolver =
                    InstrumentationRegistry.getInstrumentation().getContext().getContentResolver();
            sImmersiveModeConfirmationValue =
                    Settings.Secure.getString(resolver, IMMERSIVE_MODE_CONFIRMATIONS);
            Settings.Secure.putString(
                    resolver,
                    IMMERSIVE_MODE_CONFIRMATIONS,
                    "confirmed");
        });
        // disable transaction tracing
        InstrumentationRegistry.getInstrumentation()
                .getUiAutomation()
                .executeShellCommand("service call SurfaceFlinger 1041 i32 -1");
    }

    @AfterClass
    public static void suiteTeardown() {
        SystemUtil.runWithShellPermissionIdentity(() -> {
            // Restore the immersive mode confirmation state.
            Settings.Secure.putString(
                    InstrumentationRegistry.getInstrumentation().getContext().getContentResolver(),
                    IMMERSIVE_MODE_CONFIRMATIONS,
                    sImmersiveModeConfirmationValue);
        });
    }

    @Before
    public void setup() {
        mActivityRule.getScenario().onActivity(activity -> mActivity = activity);

        Bundle args = InstrumentationRegistry.getArguments();
        mIterations = Integer.parseInt(args.getString("iterations", "7"));
        mProfilingDurationMs = Integer.parseInt(args.getString("profiling-duration-ms", "5000"));
        mCvThreshold = Double.parseDouble(args.getString("cv-threshold", "0.01"));
        mCapturePerfettoPerRun = Boolean.parseBoolean(
                args.getString("capture-perfetto-per-run", "false"));
        SurfaceControl.Transaction t = new SurfaceControl.Transaction();
        for (int i = 0; i < MAX_BUFFERS; i++) {
            SurfaceControl sc = createSurfaceControl();
            BufferFlinger bufferTracker =
                    createBufferTracker(
                            Color.argb(
                                    getRandomColorComponent(),
                                    getRandomColorComponent(),
                                    getRandomColorComponent(),
                                    getRandomColorComponent()),
                            mActivity.getBufferTransformHint());
            bufferTracker.addBuffer(t, sc);
            t.setPosition(sc, i * 10, i * 10);
        }
        t.apply(true);
        mBufferTrackers.get(0).addBuffer(mTransaction, mSurfaceControls.get(0));
        mTransaction.show(mSurfaceControls.get(0)).apply(true);
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();

        instrumentation.waitForIdleSync();
        // Wait for device animation that shows above the activity to leave.
        try {
            waitForWindowOnTop(mActivity.getWindow());
        } catch (InterruptedException e) {
            Log.e(TAG, "Failed to wait for window", e);
        }
        // Simpleperf will be started per test run in the helper method.
    }

    @After
    public void teardown() {
        mSurfaceControls.forEach(SurfaceControl::release);
        mBufferTrackers.forEach(BufferFlinger::freeBuffers);
    }

    static int getRandomColorComponent() {
        return new Random().nextInt(155) + 100;
    }

    private final ArrayList<BufferFlinger> mBufferTrackers = new ArrayList<>();

    private BufferFlinger createBufferTracker(int color, int bufferTransformHint) {
        BufferFlinger bufferTracker = new BufferFlinger(BUFFER_COUNT, color, bufferTransformHint);
        mBufferTrackers.add(bufferTracker);
        return bufferTracker;
    }

    private final ArrayList<SurfaceControl> mSurfaceControls = new ArrayList<>();
    private SurfaceControl createSurfaceControl() {
        SurfaceControl sc = mActivity.createChildSurfaceControl();
        mSurfaceControls.add(sc);
        return sc;
    }

    static class PerfTestResult {
        final SimpleperfSession.Stats mStats;
        final ArrayMap<Integer, JankTrackerSession.Result> mJankResultsPerRun;
        final double mAvgMissedFrames;
        final double mAvgWeightedJankPerSec;
        final double mAvgTotalFrames;

        PerfTestResult(SimpleperfSession.Stats stats,
                ArrayMap<Integer, JankTrackerSession.Result> jankResultsPerRun) {
            mStats = stats;
            mJankResultsPerRun = jankResultsPerRun;

            mAvgMissedFrames = stats.mRuns.stream()
                    .mapToDouble(r -> jankResultsPerRun.get(r.mRunIndex).mMissedFrames)
                    .average()
                    .orElse(0.0);

            mAvgWeightedJankPerSec = stats.mRuns.stream()
                    .mapToDouble(r -> jankResultsPerRun.get(r.mRunIndex).mWeightedJankPerSec)
                    .average()
                    .orElse(0.0);

            mAvgTotalFrames = stats.mRuns.stream()
                    .mapToDouble(r -> jankResultsPerRun.get(r.mRunIndex).mTotalFrames)
                    .average()
                    .orElse(0.0);
        }
    }

    private PerfTestResult executeAndCalculateStats(
            LongConsumer testLogic, int iterations, String testName)
            throws Exception {
        List<SimpleperfSession.Result> runDataList = new ArrayList<>();
        ArrayMap<Integer, JankTrackerSession.Result> jankResultsMap = new ArrayMap<>();
        UiDevice uiDevice = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        String sfPid = mSimpleperfHelper.getPID("surfaceflinger");
        JankTrackerSession jankTrackerSession = new JankTrackerSession(mSurfaceControls);
        if (!mCapturePerfettoPerRun) {
            try (PerfettoSession perfettoSession = new PerfettoSession(
                    uiDevice, testName, -1, OUTPUT_DIR, mProfilingDurationMs)) {
                // Do nothing - the PerfettoSession will run for the duration specified

            }
        }

        class Workload implements Choreographer.VsyncCallback {
            private final AtomicBoolean mIsActive = new AtomicBoolean(true);
            public void stop() {
                mIsActive.set(false);
            }

            @Override
            public void onVsync(Choreographer.FrameData data) {
                if (!mIsActive.get()) {
                    return;
                }
                long vsyncId = data.getPreferredFrameTimeline().getVsyncId();
                jankTrackerSession.recordVsyncId(vsyncId);
                testLogic.accept(vsyncId);
                Choreographer.getInstance().postVsyncCallback(this);
            }
        }

        Workload workload = new Workload();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Choreographer.getInstance().postVsyncCallback(workload);
        });

        for (int i = 0; i < iterations; i++) {
            jankTrackerSession.reset();
            SimpleperfSession simplePerfSession = new SimpleperfSession(
                    uiDevice, sfPid, i, testName, OUTPUT_DIR);
            PerfettoSession perfettoSession = mCapturePerfettoPerRun
                    ? new PerfettoSession(
                            uiDevice, testName, i, OUTPUT_DIR, mProfilingDurationMs)
                    : null;

            try (SimpleperfSession s = simplePerfSession; PerfettoSession p = perfettoSession) {
                Thread.sleep(mProfilingDurationMs);
            }
            simplePerfSession.getResult().ifPresent(runDataList::add);
            jankResultsMap.put(i, jankTrackerSession.flushAndWaitForResult());
        }
        workload.stop();
        jankTrackerSession.close();

        SimpleperfSession.Stats stats =
                SimpleperfSession.Stats.calculateStats(runDataList, testName);
        return new PerfTestResult(stats, jankResultsMap);
    }

    private void runPerfTest(String testName, LongConsumer testLogic) throws Exception {
        PerfTestResult result = executeAndCalculateStats(testLogic, mIterations, testName);
        SimpleperfSession.Stats stats = result.mStats;

        String resultMessage = String.format(java.util.Locale.US,
                "%s - Result: %.2f MIPS +/- %.2f MIPS (CV: %.2f%%)\n"
                + "  Avg Missed Frames: %.2f, Avg Weighted Jank/s: %.2f, Avg Total Frames: %.2f",
                testName, stats.mMean, stats.mStdDev, stats.mCv * 100,
                result.mAvgMissedFrames, result.mAvgWeightedJankPerSec, result.mAvgTotalFrames);
        Log.i(TAG, resultMessage);

        Bundle status = new Bundle();
        status.putString(Instrumentation.REPORT_KEY_STREAMRESULT, "\n" + resultMessage);
        status.putDouble(testName + "_mips", stats.mMean);
        status.putDouble(testName + "_variance", stats.mVariance);
        status.putDouble(testName + "_stddev", stats.mStdDev);
        status.putDouble(testName + "_avg_missed_frames", result.mAvgMissedFrames);
        status.putDouble(testName + "_avg_weighted_jank_per_sec", result.mAvgWeightedJankPerSec);
        status.putDouble(testName + "_avg_total_frames", result.mAvgTotalFrames);

        InstrumentationRegistry.getInstrumentation().sendStatus(Activity.RESULT_OK, status);

        assumeTrue("Variance too high for " + testName + " (" + (stats.mCv * 100) + "%)",
                stats.mCv <= mCvThreshold);
    }


    @Test
    public void singleBuffer() throws Exception {
        runPerfTest("singleBuffer", (vsyncId) -> {
            mBufferTrackers.get(0).addBuffer(mTransaction, mSurfaceControls.get(0));
            mTransaction.setFrameTimeline(vsyncId);
            mTransaction.show(mSurfaceControls.get(0)).apply(true);
        });
    }

    @Test
    public void multipleBuffers() throws Exception {
        runPerfTest("multipleBuffers", (vsyncId) -> {
            for (int i = 0; i < MAX_BUFFERS; i++) {
                mBufferTrackers.get(i).addBuffer(mTransaction, mSurfaceControls.get(i));
                mTransaction.show(mSurfaceControls.get(i));
            }
            mTransaction.setFrameTimeline(vsyncId);
            mTransaction.apply(true);
        });
    }

    @Test
    public void multipleOpaqueBuffers() throws Exception {
        runPerfTest("multipleOpaqueBuffers", (vsyncId) -> {
            for (int i = 0; i < MAX_BUFFERS; i++) {
                mBufferTrackers.get(i).addBuffer(mTransaction, mSurfaceControls.get(i));
                mTransaction.show(mSurfaceControls.get(i))
                        .setOpaque(mSurfaceControls.get(i), true);
            }
            mTransaction.setFrameTimeline(vsyncId);
            mTransaction.apply(true);
        });
    }

    @Test
    public void geometryChanges() throws Exception {
        final int[] step = {0};
        runPerfTest("geometryChanges", (vsyncId) -> {
            step[0] = (step[0] + 1) % MAX_POSITION;
            mTransaction.setPosition(mSurfaceControls.get(0), step[0], step[0]);
            float scale = ((step[0] * MAX_SCALE) / MAX_POSITION) + 0.5f;
            mTransaction.setScale(mSurfaceControls.get(0), scale, scale);
            mTransaction.setFrameTimeline(vsyncId);
            mTransaction.show(mSurfaceControls.get(0)).apply(true);
        });
    }

    @Test
    public void geometryWithBufferChanges() throws Exception {
        final int[] step = {0};
        runPerfTest("geometryWithBufferChanges", (vsyncId) -> {
            step[0] = (step[0] + 1) % MAX_POSITION;
            mTransaction.setPosition(mSurfaceControls.get(0), step[0], step[0]);
            float scale = ((step[0] * MAX_SCALE) / MAX_POSITION) + 0.5f;
            mTransaction.setScale(mSurfaceControls.get(0), scale, scale);
            mBufferTrackers.get(0).addBuffer(mTransaction, mSurfaceControls.get(0));
            mTransaction.setFrameTimeline(vsyncId);
            mTransaction.show(mSurfaceControls.get(0)).apply(true);
        });
    }

    @Test
    public void addRemoveLayers() throws Exception {
        runPerfTest("addRemoveLayers", (vsyncId) -> {
            SurfaceControl childSurfaceControl =  new SurfaceControl.Builder()
                    .setName("childLayer").setBLASTLayer().build();
            mBufferTrackers.get(0).addBuffer(mTransaction, childSurfaceControl);
            mTransaction.reparent(childSurfaceControl, mSurfaceControls.get(0));
            mTransaction.show(childSurfaceControl).show(mSurfaceControls.get(0));
            mTransaction.setFrameTimeline(vsyncId);
            mTransaction.apply(true);
            mTransaction.remove(childSurfaceControl).apply(true);
        });
    }

    @Test
    public void displayScreenshot() throws Exception {
        runPerfTest("displayScreenshot", (vsyncId) -> {
            Bitmap screenshot =
                    InstrumentationRegistry.getInstrumentation().getUiAutomation()
                            .takeScreenshot();
            screenshot.recycle();
            mTransaction.setFrameTimeline(vsyncId);
            mTransaction.apply(true);
        });
    }

    @Test
    public void layerScreenshot() throws Exception {
        runPerfTest("layerScreenshot", (vsyncId) -> {
            Bitmap screenshot =
                    InstrumentationRegistry.getInstrumentation().getUiAutomation()
                            .takeScreenshot(mActivity.getWindow());
            screenshot.recycle();
            mTransaction.setFrameTimeline(vsyncId);
            mTransaction.apply(true);
        });
    }

    @Test
    public void bufferQueue() throws Exception {
        mActivity.mTestSurfaceView.getHolder().getSurface();
        runPerfTest("bufferQueue", (vsyncId) -> {
            SurfaceHolder holder = mActivity.mTestSurfaceView.getHolder();
            Canvas canvas = holder.lockCanvas();
            holder.unlockCanvasAndPost(canvas);
            mTransaction.setFrameTimeline(vsyncId);
            mTransaction.apply(true);
        });
    }
}
