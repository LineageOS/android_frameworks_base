/*
 * Copyright (C) 2025 The Android Open Source Project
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

import static android.content.res.Configuration.ORIENTATION_LANDSCAPE;
import static android.content.res.Configuration.ORIENTATION_PORTRAIT;
import static android.hardware.camera2.CameraMetadata.LENS_FACING_FRONT;
import static android.view.Display.TYPE_EXTERNAL;
import static android.view.Display.TYPE_INTERNAL;
import static android.view.Surface.ROTATION_0;
import static android.view.Surface.ROTATION_90;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;

import android.annotation.NonNull;
import android.compat.testing.PlatformCompatChangeRule;
import android.content.res.Configuration;
import android.platform.test.annotations.Presubmit;
import android.util.ArraySet;
import android.view.Surface;

import androidx.test.filters.SmallTest;

import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;

import java.util.function.Consumer;

/**
 * Tests for {@link AppCompatCameraRotationState}.
 *
 * Build/Install/Run:
 *  atest WmTests:AppCompatCameraRotationStateTests
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class AppCompatCameraRotationStateTests extends WindowTestsBase {
    @Rule
    public TestRule compatChangeRule = new PlatformCompatChangeRule();

    @Test
    public void testFeatureEnabled_internalDisplay_returnsCurrentDisplayRotation() {
        runTestScenario((robot) -> {
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_PORTRAIT, TYPE_INTERNAL);
            robot.makeCurrentDisplayDefault();
            // The last created display is 'current'.
            robot.configureActivityAndDisplay(ROTATION_90, ORIENTATION_PORTRAIT, TYPE_INTERNAL);

            // TODO(b/495372418): start the listener only while external display is connected.
            // robot.checkOrientationEventListenerSetUp(/* expected= */ false);
            robot.checkDisplayRotation(/* expected= */ Surface.ROTATION_90);
        });
    }

    @Test
    @Ignore("b/498068211")
    public void testFeatureEnabled_externalDisplay_returnsSensorRotation() {
        runTestScenario((robot) -> {
            robot.configureActivityAndDisplay(ROTATION_90, ORIENTATION_PORTRAIT, TYPE_INTERNAL);
            robot.makeCurrentDisplayDefault();
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_LANDSCAPE, TYPE_EXTERNAL);
            robot.checkOrientationEventListenerSetUp(/* expected= */ true);

            // Sensor rotation is continuous, and counted in the opposite direction from display
            // rotation: 360 - 100 = 260, and 260 is closest to ROTATION_270.
            robot.setSensorOrientation(100);

            // Sensor rotation should be returned on external displays, even if built-in display has
            // different rotation (for example from disabled auto-rotation).
            robot.checkDisplayRotation(/* expected= */ Surface.ROTATION_270);
        });
    }

    @Test
    @Ignore("b/498068211")
    public void testIsCameraDeviceOrientationPortrait_rotatesToLandscape_returnsFalse() {
        runTestScenario((robot) -> {
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_PORTRAIT, TYPE_INTERNAL);
            robot.makeCurrentDisplayDefault();
            // The last created display is 'current'.
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_LANDSCAPE, TYPE_EXTERNAL);
            robot.checkOrientationEventListenerSetUp(/* expected= */ true);

            // Sensor rotation is continuous, and counted in the opposite direction from display
            // rotation: 360 - 100 = 260, and 260 is closest to ROTATION_270.
            robot.setSensorOrientation(100);

            // Sensor rotation should be returned on external displays, even if built-in display has
            // different rotation (for example from disabled auto-rotation).
            robot.checkIsCameraDisplayRotationPortrait(/* expected= */ false);
        });
    }

    @Test
    public void testIsPortraitCamera_portraitSensor_true() {
        runTestScenario((robot) -> {
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_PORTRAIT, TYPE_INTERNAL);
            robot.makeCurrentDisplayDefault();
            // Sensor orientations 0 and 180 are landscape, 90 and 270 are portrait.
            robot.setupCameraSensor(90);

            // Current rotation does not affect whether camera sensor is portrait or landscape.
            robot.checkIsPortraitCamera(/* expected= */ true);
        });
    }

    @Test
    public void testIsPortraitCamera_landscapeSensor_false() {
        runTestScenario((robot) -> {
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_PORTRAIT, TYPE_INTERNAL);
            robot.makeCurrentDisplayDefault();
            // Sensor orientations 0 and 180 are landscape, 90 and 270 are portrait.
            robot.setupCameraSensor(0);

            // Current rotation does not affect whether camera sensor is portrait or landscape.
            robot.checkIsPortraitCamera(/* expected= */ false);
        });
    }

    @Test
    @Ignore("b/498068211")
    public void testIsPortraitCamera_portraitInnerDisplay_rotatesToLandscape_true() {
        runTestScenario((robot) -> {
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_PORTRAIT, TYPE_INTERNAL);
            robot.makeCurrentDisplayDefault();
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_LANDSCAPE, TYPE_EXTERNAL);
            robot.checkOrientationEventListenerSetUp(/* expected= */ true);

            // Sensor rotation is continuous, and counted in the opposite direction from display
            // rotation: 360 - 100 = 260, and 260 is closest to ROTATION_270.
            robot.setSensorOrientation(100);

            // Current rotation does not affect whether camera sensor is portrait or landscape.
            robot.checkIsPortraitCamera(/* expected= */ true);
        });
    }

    @Test
    public void testIsCamera_DeviceNaturalOrientationPortrait_landscapeDisplay_returnsFalse() {
        runTestScenario((robot) -> {
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_LANDSCAPE,
                TYPE_INTERNAL);

            // Current rotation does not affect whether camera sensor is portrait or landscape.
            robot.checkIsPortraitCamera(/* expected= */ false);
        });
    }

    @Test
    @Ignore("b/498068211")
    public void testTransformSensorOrientationToDisplayRotation_mapsCorrectly() {
        runTestScenario((robot) -> {
            // Setup external display to enable sensor orientation listener
            robot.configureActivityAndDisplay(ROTATION_90, ORIENTATION_PORTRAIT, TYPE_INTERNAL);
            robot.makeCurrentDisplayDefault();
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_LANDSCAPE, TYPE_EXTERNAL);

            // Test ROTATION_0 range: [0, 45] U (315, 360)
            robot.setSensorOrientation(10); // display rotation 350
            robot.checkDisplayRotation(Surface.ROTATION_0);
            robot.setSensorOrientation(350); // display rotation 10
            robot.checkDisplayRotation(Surface.ROTATION_0);
            robot.setSensorOrientation(315); // display rotation 45
            robot.checkDisplayRotation(Surface.ROTATION_0);

            // Test ROTATION_90 range: (45, 135]
            robot.setSensorOrientation(270); // display rotation 90
            robot.checkDisplayRotation(Surface.ROTATION_90);
            robot.setSensorOrientation(225); // display rotation 135
            robot.checkDisplayRotation(Surface.ROTATION_90);

            // Test ROTATION_180 range: (135, 225]
            robot.setSensorOrientation(180); // display rotation 180
            robot.checkDisplayRotation(Surface.ROTATION_180);
            robot.setSensorOrientation(135); // display rotation 225
            robot.checkDisplayRotation(Surface.ROTATION_180);

            // Test ROTATION_270 range: (225, 315]
            robot.setSensorOrientation(90); // display rotation 270
            robot.checkDisplayRotation(Surface.ROTATION_270);
            robot.setSensorOrientation(45); // display rotation 315
            robot.checkDisplayRotation(Surface.ROTATION_270);
        });
    }

    @Test
    @Ignore("b/498068211")
    public void testIsCameraDeviceOrientationPortrait_naturalPortrait_noRotate_returnsTrue() {
        runTestScenario((robot) -> {
            // Setup: Default display natural orientation is portrait.
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_PORTRAIT, TYPE_INTERNAL);
            robot.makeCurrentDisplayDefault();
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_LANDSCAPE, TYPE_EXTERNAL);

            // Action: Set sensor to a value that results in a natural rotation (0 or 180).
            // Sensor orientation 180 -> display rotation 180.
            robot.setSensorOrientation(180);

            // Assert: Should be considered portrait.
            robot.checkIsCameraDisplayRotationPortrait(/* expected= */ true);
        });
    }

    @Test
    @Ignore("b/498068211")
    public void testIsCameraDeviceOrientationPortrait_naturalLandscape_rotated_returnsTrue() {
        runTestScenario((robot) -> {
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_LANDSCAPE, TYPE_INTERNAL);
            robot.makeCurrentDisplayDefault();
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_LANDSCAPE, TYPE_EXTERNAL);

            // Rotate the device so that rotation sensor reports 90 degrees.
            // Sensor orientation 90 -> display rotation 270.
            robot.setSensorOrientation(90);

            // Assert: Should be considered portrait.
            robot.checkIsCameraDisplayRotationPortrait(/* expected= */ true);
        });
    }

    @Test
    @Ignore("b/498068211")
    public void testIsCameraDeviceOrientationPortrait_naturalLandscape_returnsFalse() {
        runTestScenario((robot) -> {
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_LANDSCAPE, TYPE_INTERNAL);
            robot.makeCurrentDisplayDefault();
            robot.configureActivityAndDisplay(ROTATION_0, ORIENTATION_LANDSCAPE, TYPE_EXTERNAL);

            // Rotate the device so that rotation sensor reports 90 degrees.
            // Sensor orientation 180 -> display rotation 180.
            robot.setSensorOrientation(180);

            // Assert: Should be considered landscape.
            robot.checkIsCameraDisplayRotationPortrait(/* expected= */ false);
        });
    }

    /**
     * Runs a test scenario providing a Robot.
     */
    void runTestScenario(@NonNull Consumer<AppCompatCameraInfoProviderRobotTests> consumer) {
        final AppCompatCameraInfoProviderRobotTests robot =
                new AppCompatCameraInfoProviderRobotTests(this);
        consumer.accept(robot);
    }

    private static class AppCompatCameraInfoProviderRobotTests extends AppCompatRobotBase {
        private AppCompatCameraRotationState mCameraInfoProvider;
        private final WindowManagerService mWm;
        private final CameraStateMonitor mCameraStateMonitor;

        AppCompatCameraInfoProviderRobotTests(@NonNull WindowTestsBase windowTestBase) {
            super(windowTestBase);
            mWm = windowTestBase.mWm;
            mCameraStateMonitor = mock(CameraStateMonitor.class);
            setupCameraSensor(90);
            setupAppCompatConfiguration();
        }

        @Override
        void onPostDisplayContentCreation(@NonNull DisplayContent displayContent) {
            super.onPostDisplayContentCreation(displayContent);
        }

        @Override
        void onPostActivityCreation(@NonNull ActivityRecord activity) {
            super.onPostActivityCreation(activity);
            mCameraInfoProvider = new AppCompatCameraRotationState(activity.mWmService,
                    mCameraStateMonitor);
            mCameraInfoProvider.start();
        }

        private void setupAppCompatConfiguration() {
            applyOnConf((c) -> {
                c.enableCameraCompatForceRotateTreatment(true);
            });
        }

        private void configureActivityAndDisplay(
                @Surface.Rotation int displayRotation,
                @Configuration.Orientation int naturalOrientation,
                int displayType) {
            applyOnActivity(a -> {
                dw().allowEnterDesktopMode(true);
                a.createActivityWithComponentInNewTaskAndDisplay(displayType);
                a.setIgnoreOrientationRequest(true);
                a.rotateDisplayForTopActivity(displayRotation);
                a.setDisplayNaturalOrientation(naturalOrientation);
                spyOn(a.top().mAppCompatController.getCameraOverrides());
                spyOn(a.top().info);
                doReturn(a.displayContent().getDisplayInfo()).when(
                        a.displayContent().mWmService.mDisplayManagerInternal).getDisplayInfo(
                        a.displayContent().mDisplayId);
            });
        }

        private void setupCameraSensor(int sensorRotation) {
            final CameraStateMonitor.AvailableCameraCharacteristics characteristics =
                    new CameraStateMonitor.AvailableCameraCharacteristics(LENS_FACING_FRONT,
                            new ArraySet<>(), sensorRotation);
            doReturn(characteristics).when(mCameraStateMonitor)
                    .getAvailableCameraCharacteristics(anyString());
        }

        void makeCurrentDisplayDefault() {
            doReturn(activity().displayContent()).when(mWm).getDefaultDisplayContentLocked();
        }

        void checkDisplayRotation(@Surface.Rotation int expected) {
            assertEquals(expected,
                    mCameraInfoProvider.getCameraDeviceRotation(activity().displayContent()));
        }

        void checkIsPortraitCamera(boolean expected) {
            final ActivityRecord activity = activity().top();
            final String cameraId = "camera";
            doReturn(cameraId).when(mCameraStateMonitor).getCameraId(activity);
            doReturn(new CameraStateMonitor.AvailableCameraCharacteristics(LENS_FACING_FRONT,
                    new ArraySet<>(), expected ? 90 : 0))
                    .when(mCameraStateMonitor).getAvailableCameraCharacteristics(cameraId);

            assertEquals(expected, mCameraInfoProvider.isCameraDeviceNaturalOrientationPortrait(
                    activity));
        }

        void checkIsCameraDisplayRotationPortrait(boolean expected) {
            assertEquals(expected, mCameraInfoProvider
                    .isCameraDeviceOrientationPortrait(activity().displayContent(),
                            activity().top()));
        }

        void checkOrientationEventListenerSetUp(boolean expected) {
            assertEquals(expected, mCameraInfoProvider.mOrientationEventListener != null);
        }
        void setSensorOrientation(int orientation) {
            mCameraInfoProvider.mOrientationEventListener.onOrientationChanged(orientation);
        }
    }
}
