/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static android.content.pm.ActivityInfo.OVERRIDE_CAMERA_COMPAT_DISABLE_FORCE_ROTATION;
import static android.content.pm.ActivityInfo.OVERRIDE_CAMERA_COMPAT_DISABLE_REFRESH;
import static android.content.pm.ActivityInfo.OVERRIDE_CAMERA_COMPAT_DISABLE_SIMULATE_REQUESTED_ORIENTATION;
import static android.content.pm.ActivityInfo.OVERRIDE_CAMERA_COMPAT_ENABLE_SIMULATE_REQUESTED_ORIENTATION;
import static android.content.pm.ActivityInfo.OVERRIDE_CAMERA_COMPAT_ENABLE_REFRESH_VIA_PAUSE;
import static android.content.pm.ActivityInfo.OVERRIDE_MIN_ASPECT_RATIO_ONLY_FOR_CAMERA;
import static android.content.pm.ActivityInfo.OVERRIDE_ORIENTATION_ONLY_FOR_CAMERA;
import static android.hardware.camera2.CameraManager.OVERRIDE_CAMERA_LANDSCAPE_TO_PORTRAIT;
import static android.hardware.camera2.CameraManager.OVERRIDE_CAMERA_ALLOW_LANDSCAPE_TO_PORTRAIT_OPT_IN_ONLY;
import static android.view.WindowManager.PROPERTY_CAMERA_COMPAT_ALLOW_FORCE_ROTATION;
import static android.view.WindowManager.PROPERTY_CAMERA_COMPAT_ALLOW_SIMULATE_REQUESTED_ORIENTATION;
import static android.view.WindowManager.PROPERTY_CAMERA_COMPAT_ALLOW_REFRESH;
import static android.view.WindowManager.PROPERTY_CAMERA_COMPAT_ENABLE_REFRESH_VIA_PAUSE;
import static android.view.WindowManager.PROPERTY_COMPAT_ALLOW_MIN_ASPECT_RATIO_OVERRIDE;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.window.flags.Flags.FLAG_CAMERA_COMPAT_LANDSCAPE_CAMERA_SUPPORT;
import static com.android.window.flags.Flags.FLAG_CAMERA_COMPAT_LANDSCAPE_OPT_IN;
import static com.android.window.flags.Flags.FLAG_CAMERA_COMPAT_ENABLE_SIMULATE_REQUESTED_ORIENTATION_OVERRIDE;
import static com.android.window.flags.Flags.FLAG_CAMERA_COMPAT_UNIFY_CAMERA_POLICIES;
import static com.android.window.flags.Flags.FLAG_APP_COMPAT_PROPERTIES_CACHING;

import android.compat.testing.PlatformCompatChangeRule;
import android.content.pm.PackageManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.annotation.NonNull;

import libcore.junit.util.compat.CoreCompatChangeRule.DisableCompatChanges;
import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;
import org.testng.Assert;

import java.util.function.Consumer;

/**
 * Test class for {@link AppCompatCameraOverrides}.
 * <p>
 * Build/Install/Run:
 * atest WmTests:AppCompatCameraOverridesTest
 */
@Presubmit
@RunWith(WindowTestRunner.class)
@EnableFlags(FLAG_APP_COMPAT_PROPERTIES_CACHING)
public class AppCompatCameraOverridesTest extends WindowTestsBase {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public TestRule compatChangeRule = new PlatformCompatChangeRule();

    @Test
    public void testShouldRefreshActivityForCameraCompat_flagIsDisabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(false);
            robot.conf().enableCameraCompatSimReqOrientationTreatment(false);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldRefreshActivityForCameraCompat(false);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_CAMERA_COMPAT_DISABLE_REFRESH})
    public void testShouldRefreshActivityForCameraCompat_overrideEnabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldRefreshActivityForCameraCompat(false);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_CAMERA_COMPAT_DISABLE_REFRESH})
    public void testShouldRefreshActivityForCameraCompat_propertyIsTrueAndOverride_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.prop().enable(PROPERTY_CAMERA_COMPAT_ALLOW_REFRESH);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldRefreshActivityForCameraCompat(false);
        });
    }

    @Test
    public void testShouldRefreshActivityForCameraCompat_propertyIsFalse_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.prop().disable(PROPERTY_CAMERA_COMPAT_ALLOW_REFRESH);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldRefreshActivityForCameraCompat(false);
        });
    }

    @Test
    public void testShouldRefreshActivityForCameraCompat_propertyIsTrue_returnsTrue() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.prop().enable(PROPERTY_CAMERA_COMPAT_ALLOW_REFRESH);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldRefreshActivityForCameraCompat(true);
        });
    }


    @Test
    @EnableCompatChanges({OVERRIDE_CAMERA_COMPAT_ENABLE_REFRESH_VIA_PAUSE})
    public void testShouldRefreshActivityViaPauseForCameraCompat_flagIsDisabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(false);
            robot.conf().enableCameraCompatSimReqOrientationTreatment(false);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldRefreshActivityViaPauseForCameraCompat(false);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_CAMERA_COMPAT_ENABLE_REFRESH_VIA_PAUSE})
    public void testShouldRefreshActivityViaPauseForCameraCompat_overrideEnabled_returnsTrue() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldRefreshActivityViaPauseForCameraCompat(true);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_CAMERA_COMPAT_ENABLE_REFRESH_VIA_PAUSE})
    public void testShouldRefreshActivityViaPauseForCameraCompat_propertyFalseAndOverrideFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.prop().disable(PROPERTY_CAMERA_COMPAT_ENABLE_REFRESH_VIA_PAUSE);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldRefreshActivityViaPauseForCameraCompat(false);
        });
    }

    @Test
    public void testShouldRefreshActivityViaPauseForCameraCompat_propertyIsTrue_returnsTrue() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.prop().enable(PROPERTY_CAMERA_COMPAT_ENABLE_REFRESH_VIA_PAUSE);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldRefreshActivityViaPauseForCameraCompat(true);
        });
    }

    @Test
    public void testShouldForceRotateForCameraCompat_flagIsDisabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(false);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldForceRotateForCameraCompat(false);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_CAMERA_COMPAT_DISABLE_FORCE_ROTATION})
    public void testShouldForceRotateForCameraCompat_overrideEnabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldForceRotateForCameraCompat(false);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_CAMERA_COMPAT_DISABLE_FORCE_ROTATION})
    public void testShouldForceRotateForCameraCompat_propertyIsTrueAndOverride_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.prop().enable(PROPERTY_CAMERA_COMPAT_ALLOW_FORCE_ROTATION);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldForceRotateForCameraCompat(false);
        });
    }

    @Test
    public void testShouldForceRotateForCameraCompat_propertyIsFalse_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.prop().disable(PROPERTY_CAMERA_COMPAT_ALLOW_FORCE_ROTATION);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldForceRotateForCameraCompat(false);
        });
    }

    @Test
    public void testShouldForceRotateForCameraCompat_propertyIsTrue_returnsTrue() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.prop().enable(PROPERTY_CAMERA_COMPAT_ALLOW_FORCE_ROTATION);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldForceRotateForCameraCompat(true);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_CAMERA_COMPAT_DISABLE_SIMULATE_REQUESTED_ORIENTATION})
    public void testShouldApplyCameraCompatFreeformTreatment_disablePropertyOn_returnsFalse() {
        runTestScenario((robot) -> {
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplySimReqOrientationOptOutForCameraCompat(false);
        });
    }

    @Test
    public void testShouldApplyCameraCompatFreeformTreatment_optedOutViaProperty_returnsFalse() {
        runTestScenario((robot) -> {
            robot.activity().createActivityWithComponentInNewTask();

            robot.prop().disable(PROPERTY_CAMERA_COMPAT_ALLOW_SIMULATE_REQUESTED_ORIENTATION);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplySimReqOrientationOptOutForCameraCompat(false);
        });
    }

    @Test
    public void testShouldApplyCameraCompatFreeformTreatment_notOptedOut_flagEnabled_returnsTrue() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.applyOnActivity((a) -> {
                a.createActivityWithComponentInNewTask();
                robot.prop().enable(PROPERTY_CAMERA_COMPAT_ALLOW_SIMULATE_REQUESTED_ORIENTATION);
            });

            robot.checkShouldApplySimReqOrientationOptOutForCameraCompat(true);
        });
    }

    @Test
    public void testShouldApplyCameraCompatFreeformTreatment_disabledViaConfig_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.conf().enableCameraCompatSimReqOrientationTreatment(false);
            robot.applyOnActivity((a) -> {
                a.createActivityWithComponentInNewTask();
                robot.prop().enable(PROPERTY_CAMERA_COMPAT_ALLOW_SIMULATE_REQUESTED_ORIENTATION);
            });

            robot.checkShouldApplySimReqOrientationOptOutForCameraCompat(false);
        });
    }

    @Test
    @EnableFlags(FLAG_CAMERA_COMPAT_UNIFY_CAMERA_POLICIES)
    public void testShouldApplyCameraCompatTreatment_forceRotateOptedOutViaOverride_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.conf().enableCameraCompatSimReqOrientationTreatment(false);

            robot.prop().enable(PROPERTY_CAMERA_COMPAT_ALLOW_FORCE_ROTATION);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplySimReqOrientationOptOutForCameraCompat(false);
        });
    }


    @Test
    @EnableFlags(FLAG_CAMERA_COMPAT_UNIFY_CAMERA_POLICIES)
    public void testShouldApplyCameraCompatTreatment_forceRotateOptedOutViaManifest_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.applyOnActivity((a) -> {
                a.createActivityWithComponentInNewTask();
                robot.prop().disable(PROPERTY_CAMERA_COMPAT_ALLOW_FORCE_ROTATION);
            });

            robot.checkShouldApplySimReqOrientationOptOutForCameraCompat(false);
        });
    }

    @Test
    @DisableFlags(FLAG_CAMERA_COMPAT_LANDSCAPE_CAMERA_SUPPORT)
    public void testShouldApplyCameraSensorSandboxingOptOut_flagDisabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatLandscapeToPortraitTreatment(true);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplyCameraSensorSandboxingOptOut(false);
        });
    }

    @Test
    @EnableFlags(FLAG_CAMERA_COMPAT_LANDSCAPE_CAMERA_SUPPORT)
    public void testShouldApplyCameraSensorSandboxingOptOut_disabledViaConfig_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatLandscapeToPortraitTreatment(false);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplyCameraSensorSandboxingOptOut(false);
        });
    }

    @Test
    @EnableFlags(FLAG_CAMERA_COMPAT_LANDSCAPE_CAMERA_SUPPORT)
    @DisableCompatChanges({OVERRIDE_CAMERA_LANDSCAPE_TO_PORTRAIT})
    public void testShouldApplyCameraSensorSandboxingOptOut_perAppOverrideDisabled_returnFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatLandscapeToPortraitTreatment(true);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplyCameraSensorSandboxingOptOut(false);
        });
    }

    @Test
    @EnableFlags(FLAG_CAMERA_COMPAT_LANDSCAPE_CAMERA_SUPPORT)
    public void testShouldApplyCameraSensorSandboxingOptOut_manifestOptOut_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatLandscapeToPortraitTreatment(true);
            robot.applyOnActivity((a) -> {
                a.createActivityWithComponentInNewTask();
                robot.prop().disable(PackageManager.PROPERTY_COMPAT_OVERRIDE_LANDSCAPE_TO_PORTRAIT);
            });

            robot.checkShouldApplyCameraSensorSandboxingOptOut(false);
        });
    }

    @Test
    @EnableFlags(FLAG_CAMERA_COMPAT_LANDSCAPE_CAMERA_SUPPORT)
    public void testShouldApplyCameraSensorSandboxingOptOut_simReqOrientDisabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(false);
            robot.conf().enableCameraCompatLandscapeToPortraitTreatment(true);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplyCameraSensorSandboxingOptOut(false);
        });
    }

    @Test
    @EnableFlags(FLAG_CAMERA_COMPAT_LANDSCAPE_CAMERA_SUPPORT)
    public void testShouldApplyCameraSensorSandboxingOptOut_enabled_returnsTrue() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatLandscapeToPortraitTreatment(true);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplyCameraSensorSandboxingOptOut(true);
        });
    }

    @Test
    @DisableFlags(FLAG_CAMERA_COMPAT_LANDSCAPE_OPT_IN)
    @EnableFlags(FLAG_CAMERA_COMPAT_LANDSCAPE_CAMERA_SUPPORT)
    public void testShouldApplyCameraSensorSandboxingOptIn_flagDisabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatLandscapeToPortraitTreatment(true);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplyCameraSensorSandboxingOptIn(false);
        });
    }

    @Test
    @EnableFlags({FLAG_CAMERA_COMPAT_LANDSCAPE_CAMERA_SUPPORT, FLAG_CAMERA_COMPAT_LANDSCAPE_OPT_IN,
            FLAG_CAMERA_COMPAT_ENABLE_SIMULATE_REQUESTED_ORIENTATION_OVERRIDE})
    @DisableCompatChanges({OVERRIDE_CAMERA_ALLOW_LANDSCAPE_TO_PORTRAIT_OPT_IN_ONLY})
    public void testShouldApplyCameraSensorSandboxingOptIn_overrideDisabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatLandscapeToPortraitTreatment(true);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplyCameraSensorSandboxingOptIn(false);
        });
    }

    @Test
    @EnableFlags({FLAG_CAMERA_COMPAT_LANDSCAPE_CAMERA_SUPPORT, FLAG_CAMERA_COMPAT_LANDSCAPE_OPT_IN,
            FLAG_CAMERA_COMPAT_ENABLE_SIMULATE_REQUESTED_ORIENTATION_OVERRIDE})
    @EnableCompatChanges({OVERRIDE_CAMERA_ALLOW_LANDSCAPE_TO_PORTRAIT_OPT_IN_ONLY,
            OVERRIDE_CAMERA_COMPAT_ENABLE_SIMULATE_REQUESTED_ORIENTATION})
    public void testShouldApplyCameraSensorSandboxingOptIn_enabled_returnsTrue() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatLandscapeToPortraitTreatment(true);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplyCameraSensorSandboxingOptIn(true);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_ORIENTATION_ONLY_FOR_CAMERA,
            OVERRIDE_MIN_ASPECT_RATIO_ONLY_FOR_CAMERA})
    public void testShouldRecomputeConfigurationForFreeformTreatmentWithOptOutMechanism() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSplitScreenAspectRatio(true);
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.applyOnActivity((a) -> {
                a.createActivityWithComponentInNewTask();
                robot.prop().enable(PROPERTY_CAMERA_COMPAT_ALLOW_SIMULATE_REQUESTED_ORIENTATION);
            });

            robot.checkShouldApplySimReqOrientationOptOutForCameraCompat(true);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_ORIENTATION_ONLY_FOR_CAMERA})
    public void shouldOverrideOrientationForCamera_overrideEnabled_returnsTrue() {
        runTestScenario((robot) -> {
            robot.activity().createActivityWithComponent();

            robot.checkIsOverrideOrientationForCameraEnabled(/* expected */ true);
        });
    }

    @Test
    @DisableFlags(FLAG_CAMERA_COMPAT_UNIFY_CAMERA_POLICIES)
    @EnableCompatChanges({OVERRIDE_ORIENTATION_ONLY_FOR_CAMERA})
    public void shouldOverrideOrientationForCamera_forceRotate_overrideEnabled_returnsTrue() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatForceRotateTreatment(true);
            robot.activity().createActivityWithComponent();

            robot.checkIsOverrideOrientationForCameraEnabled(/* expected */ true);
        });
    }

    @Test
    @EnableFlags(FLAG_CAMERA_COMPAT_UNIFY_CAMERA_POLICIES)
    @EnableCompatChanges({OVERRIDE_ORIENTATION_ONLY_FOR_CAMERA})
    public void shouldOverrideOrientationForCamera_simReqOrientation_overrideEnabled_returnsTrue() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.activity().createActivityWithComponent();

            robot.checkIsOverrideOrientationForCameraEnabled(/* expected */ true);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_MIN_ASPECT_RATIO_ONLY_FOR_CAMERA})
    public void shouldOverrideMinAspectRatioForCamera_overrideEnabled_returnsTrue() {
        runTestScenario((robot) -> {
            robot.activity().createActivityWithComponent();

            robot.checkIsOverrideMinAspectRatioForCameraEnabled(/* expected */ true);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_MIN_ASPECT_RATIO_ONLY_FOR_CAMERA})
    public void shouldOverrideMinAspectRatioForCamera_propertyTrue_overrideEnabled_returnsTrue() {
        runTestScenario((robot) -> {
            robot.prop().enable(PROPERTY_COMPAT_ALLOW_MIN_ASPECT_RATIO_OVERRIDE);
            robot.activity().createActivityWithComponent();

            robot.checkIsOverrideMinAspectRatioForCameraEnabled(/* expected */ true);
        });
    }

    @Test
    @DisableCompatChanges({OVERRIDE_MIN_ASPECT_RATIO_ONLY_FOR_CAMERA})
    public void shouldOverrideMinAspectRatioForCamera_propertyTrue_overrideDisabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.prop().enable(PROPERTY_COMPAT_ALLOW_MIN_ASPECT_RATIO_OVERRIDE);
            robot.activity().createActivityWithComponent();

            robot.checkIsOverrideMinAspectRatioForCameraEnabled(/* expected */ false);
        });
    }

    @Test
    @DisableCompatChanges({OVERRIDE_MIN_ASPECT_RATIO_ONLY_FOR_CAMERA})
    public void shouldOverrideMinAspectRatioForCamera_overrideDisabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.activity().createActivityWithComponent();

            robot.checkIsOverrideMinAspectRatioForCameraEnabled(/* expected */ false);
        });
    }

    @Test
    @EnableCompatChanges({OVERRIDE_MIN_ASPECT_RATIO_ONLY_FOR_CAMERA})
    public void shouldOverrideMinAspectRatioForCamera_propertyFalse_overrideEnabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.prop().disable(PROPERTY_COMPAT_ALLOW_MIN_ASPECT_RATIO_OVERRIDE);
            robot.activity().createActivityWithComponent();

            robot.checkIsOverrideMinAspectRatioForCameraEnabled(/* expected */ false);
        });
    }

    @Test
    @DisableCompatChanges({OVERRIDE_MIN_ASPECT_RATIO_ONLY_FOR_CAMERA})
    public void shouldOverrideMinAspectRatioForCamera_propertyFalse_noOverride_returnsFalse() {
        runTestScenario((robot) -> {
            robot.prop().disable(PROPERTY_COMPAT_ALLOW_MIN_ASPECT_RATIO_OVERRIDE);
            robot.activity().createActivityWithComponent();

            robot.checkIsOverrideMinAspectRatioForCameraEnabled(/* expected */ false);
        });
    }

    @Test
    @EnableFlags(FLAG_CAMERA_COMPAT_ENABLE_SIMULATE_REQUESTED_ORIENTATION_OVERRIDE)
    @EnableCompatChanges({OVERRIDE_CAMERA_COMPAT_ENABLE_SIMULATE_REQUESTED_ORIENTATION})
    public void testShouldApplyCameraCompatSimReqOrientationTreatment_enableOverride_returnsTrue() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatSimReqOrientationHeuristic(false);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplySimReqOrientationOptInForCameraCompat(true);
        });
    }

    @Test
    @EnableFlags(FLAG_CAMERA_COMPAT_ENABLE_SIMULATE_REQUESTED_ORIENTATION_OVERRIDE)
    @EnableCompatChanges({OVERRIDE_CAMERA_COMPAT_ENABLE_SIMULATE_REQUESTED_ORIENTATION})
    public void testShouldApplyCameraCompatSimReq_enableOverride_propertyOptOut_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatSimReqOrientationHeuristic(false);
            robot.prop().disable(PROPERTY_CAMERA_COMPAT_ALLOW_SIMULATE_REQUESTED_ORIENTATION);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplySimReqOrientationOptInForCameraCompat(false);
        });
    }

    @Test
    @DisableFlags(FLAG_CAMERA_COMPAT_ENABLE_SIMULATE_REQUESTED_ORIENTATION_OVERRIDE)
    @EnableCompatChanges({OVERRIDE_CAMERA_COMPAT_ENABLE_SIMULATE_REQUESTED_ORIENTATION})
    public void testShouldApplyCameraCompatSimReq_flagDisabled_optedIn_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatSimReqOrientationHeuristic(false);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplySimReqOrientationOptInForCameraCompat(false);
        });
    }

    @Test
    public void testShouldApplyCameraCompatSimReq_heuristicDisabled_returnsFalse() {
        runTestScenario((robot) -> {
            robot.conf().enableCameraCompatSimReqOrientationTreatment(true);
            robot.conf().enableCameraCompatSimReqOrientationHeuristic(false);
            robot.activity().createActivityWithComponentInNewTask();

            robot.checkShouldApplySimReqOrientationOptOutForCameraCompat(false);
        });
    }


    /**
     * Runs a test scenario providing a Robot.
     */
    void runTestScenario(@NonNull Consumer<CameraOverridesRobotTest> consumer) {
        final CameraOverridesRobotTest robot = new CameraOverridesRobotTest(this);
        consumer.accept(robot);
    }

    private static class CameraOverridesRobotTest extends AppCompatRobotBase {

        CameraOverridesRobotTest(@NonNull WindowTestsBase windowTestBase) {
            super(windowTestBase);
        }

        @Override
        void onPostDisplayContentCreation(@NonNull DisplayContent displayContent) {
            super.onPostDisplayContentCreation(displayContent);
            spyOn(displayContent.mWmService.mAppCompatCameraPolicy);
        }

        void checkShouldRefreshActivityForCameraCompat(boolean expected) {
            Assert.assertEquals(getAppCompatCameraOverrides()
                    .shouldRefreshActivityForCameraCompat(), expected);
        }

        void checkShouldRefreshActivityViaPauseForCameraCompat(boolean expected) {
            Assert.assertEquals(getAppCompatCameraOverrides()
                    .shouldRefreshActivityViaPauseForCameraCompat(), expected);
        }

        void checkShouldForceRotateForCameraCompat(boolean expected) {
            Assert.assertEquals(getAppCompatCameraOverrides()
                    .shouldForceRotateForCameraCompat(), expected);
        }

        void checkShouldApplySimReqOrientationOptOutForCameraCompat(boolean expected) {
            Assert.assertEquals(getAppCompatCameraOverrides()
                    .shouldApplyCameraCompatSimReqOrientationOptOut(), expected);
        }

        void checkShouldApplySimReqOrientationOptInForCameraCompat(boolean expected) {
            Assert.assertEquals(getAppCompatCameraOverrides()
                    .shouldApplyCameraCompatSimReqOrientationOptIn(), expected);
        }

        void checkShouldApplyCameraSensorSandboxingOptOut(boolean expected) {
            Assert.assertEquals(getAppCompatCameraOverrides()
                    .shouldApplyCameraSensorSandboxingOptOut(),
                    expected);
        }

        void checkShouldApplyCameraSensorSandboxingOptIn(boolean expected) {
            Assert.assertEquals(getAppCompatCameraOverrides()
                    .shouldApplyCameraSensorSandboxingOptIn(),
                    expected);
        }

        void checkIsOverrideMinAspectRatioForCameraEnabled(boolean expected) {
            Assert.assertEquals(getAppCompatCameraOverrides()
                    .isOverrideMinAspectRatioForCameraEnabled(), expected);
        }

        void checkIsOverrideOrientationForCameraEnabled(boolean expected) {
            Assert.assertEquals(getAppCompatCameraOverrides()
                    .isOverrideOrientationOnlyForCameraEnabled(), expected);
        }

        private AppCompatCameraOverrides getAppCompatCameraOverrides() {
            return activity().top().mAppCompatController.getCameraOverrides();
        }
    }
}
