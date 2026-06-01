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

import static android.os.Build.HW_TIMEOUT_MULTIPLIER;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Dialog;
import android.app.Instrumentation;
import android.app.WindowConfiguration;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.util.Log;
import android.view.Gravity;
import android.view.InsetsFrameProvider;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

import com.android.server.wm.utils.CommonUtils;
import com.android.window.flags.Flags;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@Presubmit
public class WindowLayoutObserverTests {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule(
            SetFlagsRule.DefaultInitValueType.DEVICE_DEFAULT);

    private static final String TAG = "WindowLayoutObserverTests";
    private static final int WAIT_TIMEOUT_MS = 5000 * HW_TIMEOUT_MULTIPLIER;

    private WindowManager mWindowManager;
    private TestActivity mActivity;
    private Dialog mDialog;
    private View mOverlayView;

    @Before
    public void setUp() {
        CommonUtils.dismissKeyguard();
        mWindowManager = getInstrumentation().getContext().getSystemService(WindowManager.class);
    }

    @After
    public void tearDown() {
        if (mOverlayView != null) {
            mWindowManager.removeView(mOverlayView);
        }
        if (mDialog != null) {
            mDialog.dismiss();
        }
        if (mActivity != null) {
            CommonUtils.waitUntilActivityRemoved(mActivity);
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ASYNC_RELAYOUT_ON_ACTIVITY_LAUNCH) // For end-to-end test coverage.
    public void testRegularCallbackOnLaunch() {
        mActivity = TestActivity.launch();

        assertThat(mActivity.mCountOnApplyWindowInsets).isAtMost(1);
        assertThat(mActivity.mCountOnGlobalLayout).isAtMost(1);
    }

    @Test
    public void testLocationOnScreenChangedByInsets() {
        mActivity = TestActivity.launch();
        final int[] location = new int[2];
        final int[] locationWithOverlay = new int[2];
        final CountDownLatch onOverlayInsetsVisible = new CountDownLatch(1);
        getInstrumentation().runOnMainSync(() -> {
            final int fitInsetsType = WindowInsets.Type.systemOverlays();
            final Dialog dialog = new Dialog(mActivity);
            mDialog = dialog;
            final View view = new View(mActivity);
            final Rect activityBounds = mActivity.getWindowManager()
                    .getCurrentWindowMetrics().getBounds();
            dialog.setTitle("TestDialog");
            dialog.setContentView(view, new FrameLayout.LayoutParams(
                    activityBounds.width() / 2, activityBounds.height() / 2));
            dialog.getWindow().getAttributes().setFitInsetsTypes(fitInsetsType);
            dialog.getWindow().getDecorView().setOnApplyWindowInsetsListener((v, insets) -> {
                Log.d(TAG, "TestDialog onApplyWindowInsets: " + insets);
                if (insets.isVisible(fitInsetsType)) {
                    view.getLocationOnScreen(locationWithOverlay);
                    onOverlayInsetsVisible.countDown();
                }
                return v.onApplyWindowInsets(insets);
            });
            view.post(() -> {
                view.getLocationOnScreen(location);
                // Add an overlay window with providing the insets to affect the position of dialog.
                mOverlayView = new View(mActivity);
                mOverlayView.setBackgroundColor(0xaaaaffaa);
                final WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY);
                params.setTitle("TestSystemOverlays");
                params.setFitInsetsTypes(0);
                params.width = WindowManager.LayoutParams.MATCH_PARENT;
                params.height = activityBounds.height() / 3;
                params.gravity = Gravity.BOTTOM;
                params.providedInsets = new InsetsFrameProvider[] {
                        new InsetsFrameProvider(null /* owner */, 0 /* index */, fitInsetsType)
                };
                mWindowManager.addView(mOverlayView, params);
            });
            dialog.show();
        });

        try {
            if (!onOverlayInsetsVisible.await(WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                throw new AssertionError("Overlay insets did not become visible");
            }
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
        Log.d(TAG, "Original location: " + Arrays.toString(location)
                + ", location with overlay:" + Arrays.toString(locationWithOverlay));
        // Verify that the window position in AttachInfo changes when insets occupy screen space.
        assertThat(locationWithOverlay).isNotEqualTo(location);
    }

    public static class TestActivity extends Activity {

        static TestActivity launch() {
            final Instrumentation instrumentation = getInstrumentation();
            final Context context = instrumentation.getContext();
            final Intent intent = new Intent(context, TestActivity.class)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            final ActivityOptions options = ActivityOptions.makeBasic();
            options.setLaunchWindowingMode(WindowConfiguration.WINDOWING_MODE_FULLSCREEN);
            final TestActivity activity = (TestActivity) instrumentation.startActivitySync(
                    intent, options.toBundle());
            try {
                if (!activity.mLaunchLatch.await(WAIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    throw new AssertionError("Failed to launch " + intent);
                }
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            return activity;
        }

        final CountDownLatch mLaunchLatch = new CountDownLatch(1);
        int mCountOnApplyWindowInsets;
        int mCountOnGlobalLayout;

        @Override
        protected void onCreate(@Nullable Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            requestWindowFeature(Window.FEATURE_NO_TITLE);

            final View rootView = getWindow().getDecorView();
            rootView.setOnApplyWindowInsetsListener((view, windowInsets) -> {
                mCountOnApplyWindowInsets++;
                return view.onApplyWindowInsets(windowInsets);
            });
            rootView.getViewTreeObserver().addOnGlobalLayoutListener(
                    () -> mCountOnGlobalLayout++);
            rootView.post(mLaunchLatch::countDown);
        }
    }
}
