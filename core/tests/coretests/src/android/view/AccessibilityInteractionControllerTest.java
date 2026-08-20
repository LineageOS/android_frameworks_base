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

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.mockito.ArgumentMatchers.eq;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.Service;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.Process;
import android.os.SystemClock;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityTestActivity;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.accessibility.IWindowSurfaceInfoCallback;

import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.rule.ActivityTestRule;

import com.android.compatibility.common.util.TestUtils;
import com.android.frameworks.coretests.R;

import org.junit.After;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.List;
import java.util.concurrent.TimeoutException;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
public class AccessibilityInteractionControllerTest {
    static final long TIMEOUT_DEFAULT = 10000; // 10 seconds

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static Instrumentation sInstrumentation;
    private static UiAutomation sUiAutomation;

    @Rule
    public ActivityTestRule<AccessibilityTestActivity> mActivityRule = new ActivityTestRule<>(
            AccessibilityTestActivity.class, false, false);

    private AccessibilityInteractionController mAccessibilityInteractionController;
    private ViewRootImpl mViewRootImpl;
    private View mButton;

    @BeforeClass
    public static void oneTimeSetup() {
        sInstrumentation = InstrumentationRegistry.getInstrumentation();
        sUiAutomation = sInstrumentation.getUiAutomation();
    }

    @AfterClass
    public static void postTestTearDown() {
        sUiAutomation.destroy();
    }

    @Before
    public void setUp() throws Throwable {
        launchActivity();
        enableTouchExploration(true);
        mActivityRule.runOnUiThread(() -> {
            mViewRootImpl = mActivityRule.getActivity().getWindow().getDecorView()
                    .getViewRootImpl();
            mButton = mActivityRule.getActivity().findViewById(R.id.appNameBtn);
        });
        mAccessibilityInteractionController =
                mViewRootImpl.getAccessibilityInteractionController();
    }

    @After
    public void tearDown() {
        enableTouchExploration(false);
    }

    @Test
    public void clearAccessibilityFocus_shouldClearFocus() throws Exception {
        performAccessibilityFocus("com.android.frameworks.coretests:id/appNameBtn");
        assertWithMessage("Button should have a11y focus").that(
                mButton.isAccessibilityFocused()).isTrue();
        mAccessibilityInteractionController.clearAccessibilityFocusClientThread();
        sInstrumentation.waitForIdleSync();
        assertWithMessage("Button should not have a11y focus").that(
                mButton.isAccessibilityFocused()).isFalse();
    }

    @Test
    public void clearAccessibilityFocus_uiThread_shouldClearFocus() throws Exception {
        performAccessibilityFocus("com.android.frameworks.coretests:id/appNameBtn");
        assertWithMessage("Button should have a11y focus").that(
                mButton.isAccessibilityFocused()).isTrue();
        sInstrumentation.runOnMainSync(() ->
                mAccessibilityInteractionController.clearAccessibilityFocusClientThread());
        assertWithMessage("Button should not have a11y focus").that(
                mButton.isAccessibilityFocused()).isFalse();
    }

    @Test
    public void clearAccessibilityFocus_sensitiveRootView_shouldClearFocus()
            throws Exception {
        final View rootView = mButton.getRootView();
        assertThat(rootView).isNotNull();
        try {
            rootView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES);
            performAccessibilityFocus("com.android.frameworks.coretests:id/appNameBtn");
            assertWithMessage("Button should have a11y focus").that(
                    mButton.isAccessibilityFocused()).isTrue();
            sInstrumentation.runOnMainSync(() ->
                    mAccessibilityInteractionController.clearAccessibilityFocusClientThread());
            assertWithMessage("Button should not have a11y focus").that(
                    mButton.isAccessibilityFocused()).isFalse();
        } finally {
            rootView.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_AUTO);
        }
    }

    @Test
    @EnableFlags(android.view.accessibility.Flags.FLAG_FIX_TAKE_SCREENSHOT_OF_WINDOW_BOUNDS)
    public void getWindowSurfaceInfo_flagOn_shouldCallCallbackWithBounds()
            throws Exception {
        final ViewRootImpl vri = mButton.getRootView().getViewRootImpl();
        IWindowSurfaceInfoCallback callback = Mockito.mock(IWindowSurfaceInfoCallback.class);

        sInstrumentation.runOnMainSync(() ->
                mAccessibilityInteractionController.getWindowSurfaceInfoClientThread(callback));
        sInstrumentation.waitForIdleSync();

        ArgumentCaptor<SurfaceControl> scCaptor = ArgumentCaptor.forClass(SurfaceControl.class);
        ArgumentCaptor<Rect> rectCaptor =
                ArgumentCaptor.forClass(Rect.class);
        Mockito.verify(callback).provideWindowSurfaceInfoWithBounds(
                eq(vri.getWindowFlags()),
                eq(Process.myUid()),
                scCaptor.capture(),
                rectCaptor.capture());

        SurfaceControl providedSc = scCaptor.getValue();
        assertThat(providedSc).isNotSameInstanceAs(vri.getSurfaceControl());
        assertThat(providedSc.isSameSurface(vri.getSurfaceControl())).isTrue();

        Rect insets = vri.mWindowAttributes.surfaceInsets;
        assertThat(rectCaptor.getValue()).isEqualTo(new Rect(
                insets.left, insets.top,
                insets.left + vri.getView().getWidth(),
                insets.top + vri.getView().getHeight()));
    }

    @Test
    @DisableFlags(android.view.accessibility.Flags.FLAG_FIX_TAKE_SCREENSHOT_OF_WINDOW_BOUNDS)
    public void getWindowSurfaceInfo_flagOff_shouldCallCallbackWithoutBounds_CopiedFromVri()
            throws Exception {
        final ViewRootImpl vri = mButton.getRootView().getViewRootImpl();
        IWindowSurfaceInfoCallback callback = Mockito.mock(IWindowSurfaceInfoCallback.class);

        sInstrumentation.runOnMainSync(() ->
                mAccessibilityInteractionController.getWindowSurfaceInfoClientThread(callback));
        sInstrumentation.waitForIdleSync();

        ArgumentCaptor<SurfaceControl> scCaptor = ArgumentCaptor.forClass(SurfaceControl.class);
        Mockito.verify(callback).provideWindowSurfaceInfo(
                eq(vri.getWindowFlags()),
                eq(Process.myUid()),
                scCaptor.capture());

        SurfaceControl providedSc = scCaptor.getValue();
        assertThat(providedSc).isNotSameInstanceAs(vri.getSurfaceControl());
        assertThat(providedSc.isSameSurface(vri.getSurfaceControl())).isTrue();
    }

    @Test
    public void getRootView_isUnimportant_returnsRoot() {
        mViewRootImpl.getView().setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        assertThat(mAccessibilityInteractionController.getRootView())
                .isEqualTo(mViewRootImpl.getView());
    }

    private void launchActivity() {
        final Object waitObject = new Object();
        final int[] location = new int[2];
        final StringBuilder activityPackage = new StringBuilder();
        final Rect bounds = new Rect();
        final StringBuilder activityTitle = new StringBuilder();
        try {
            final long executionStartTimeMillis = SystemClock.uptimeMillis();
            sUiAutomation.setOnAccessibilityEventListener((event) -> {
                if (event.getEventTime() < executionStartTimeMillis) {
                    return;
                }
                synchronized (waitObject) {
                    waitObject.notifyAll();
                }
            });
            enableRetrieveAccessibilityWindows();

            final Activity activity = mActivityRule.launchActivity(null);
            sInstrumentation.runOnMainSync(() -> {
                activity.getWindow().getDecorView().getLocationOnScreen(location);
                activityPackage.append(activity.getPackageName());
                activityTitle.append(activity.getTitle());
            });
            sInstrumentation.waitForIdleSync();

            TestUtils.waitOn(waitObject, () -> {
                final AccessibilityWindowInfo window = findWindowByTitle(activityTitle);
                if (window == null) return false;
                window.getBoundsInScreen(bounds);
                activity.getWindow().getDecorView().getLocationOnScreen(location);
                if (bounds.isEmpty()) {
                    return false;
                }
                return (!bounds.isEmpty())
                        && (bounds.left == location[0]) && (bounds.top == location[1]);
            }, TIMEOUT_DEFAULT, "Launch Activity");
        } finally {
            sUiAutomation.setOnAccessibilityEventListener(null);
        }
    }

    private void enableRetrieveAccessibilityWindows() {
        AccessibilityServiceInfo info = sUiAutomation.getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        sUiAutomation.setServiceInfo(info);
    }

    private void enableTouchExploration(boolean enabled) {
        final Object waitObject = new Object();
        final AccessibilityManager accessibilityManager =
                (AccessibilityManager) sInstrumentation.getContext().getSystemService(
                        Service.ACCESSIBILITY_SERVICE);
        final AccessibilityManager.TouchExplorationStateChangeListener listener = status -> {
            synchronized (waitObject) {
                waitObject.notifyAll();
            }
        };
        try {
            accessibilityManager.addTouchExplorationStateChangeListener(listener);
            final AccessibilityServiceInfo info = sUiAutomation.getServiceInfo();
            if (enabled) {
                info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE;
            } else {
                info.flags &= ~AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE;
            }
            sUiAutomation.setServiceInfo(info);
            TestUtils.waitOn(waitObject,
                    () -> accessibilityManager.isTouchExplorationEnabled() == enabled,
                    TIMEOUT_DEFAULT,
                    (enabled ? "Enable" : "Disable") + "touch exploration");
        } finally {
            accessibilityManager.removeTouchExplorationStateChangeListener(listener);
        }
    }

    private void performAccessibilityFocus(String viewId) throws TimeoutException {
        final AccessibilityNodeInfo node = sUiAutomation.getRootInActiveWindow()
                .findAccessibilityNodeInfosByViewId(viewId).get(0);
        // Perform an action and wait for an event
        sUiAutomation.executeAndWaitForEvent(
                () -> node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS),
                event -> event.getEventType() == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED,
                TIMEOUT_DEFAULT);
        node.refresh();
    }

    private AccessibilityWindowInfo findWindowByTitle(CharSequence title) {
        final List<AccessibilityWindowInfo> windows = sUiAutomation.getWindows();
        AccessibilityWindowInfo returnValue = null;
        for (int i = 0; i < windows.size(); i++) {
            final AccessibilityWindowInfo window = windows.get(i);
            if (TextUtils.equals(title, window.getTitle())) {
                returnValue = window;
            } else {
                window.recycle();
            }
        }
        return returnValue;
    }
}
