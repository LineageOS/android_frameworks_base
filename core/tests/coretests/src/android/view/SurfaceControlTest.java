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

package android.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.os.Binder;
import android.os.IBinder;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsDisabled;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.window.ScreenCaptureInternal;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.graphics.surfaceflinger.flags.Flags;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@Presubmit
@RunWith(AndroidJUnit4.class)
public class SurfaceControlTest {

    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Test
    public void testMirrorSurface_invalidMirrorRoot() {
        SurfaceControl invalidSurfaceControl = new SurfaceControl();
        SurfaceControl mirror = SurfaceControl.mirrorSurface(invalidSurfaceControl);
        assertFalse(mirror.isValid());
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorSurfaceWithCrop_invalidMirrorRoot() {
        SurfaceControl invalidSurfaceControl = new SurfaceControl();
        SurfaceControl cropBy = new SurfaceControl.Builder().setName("cropBy").build();
        SurfaceControl mirror = SurfaceControl.mirrorWithCrop(invalidSurfaceControl, cropBy);
        assertFalse(mirror.isValid());
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorSurfaceWithCrop_nullBounds() {
        SurfaceControl source = new SurfaceControl.Builder().setName("source").build();
        SurfaceControl mirror = SurfaceControl.mirrorWithCrop(source, null);
        assertTrue(mirror.isValid());
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorSurfaceWithCrop_validBounds() {
        SurfaceControl source = new SurfaceControl.Builder().setName("source").build();
        SurfaceControl cropBy = new SurfaceControl.Builder().setName("cropBy").build();
        SurfaceControl mirror = SurfaceControl.mirrorWithCrop(source, cropBy);
        assertTrue(mirror.isValid());
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_MIRROR_WITH_CROP)
    public void testMirrorSurfaceWithCrop_withStopAt() {
        SurfaceControl source = new SurfaceControl.Builder().setName("source").build();
        SurfaceControl stopAt = new SurfaceControl.Builder().setName("stopAt").build();
        SurfaceControl cropBy = new SurfaceControl.Builder().setName("cropBy").build();
        SurfaceControl mirror = SurfaceControl.mirrorWithCrop(source, stopAt, cropBy);
        assertTrue(mirror.isValid());
    }

    @Test
    public void testTransactionTakeScreenshot_display() {
        // We are just exercising the API here. Validating the actual screenshot
        // functionality is done in the native tests.
        SurfaceControl.Transaction transaction = new SurfaceControl.Transaction();
        IBinder displayToken = new Binder();
        ScreenCaptureInternal.DisplayCaptureArgs captureArgs =
                new ScreenCaptureInternal.DisplayCaptureArgs.Builder(displayToken).build();
        ScreenCaptureInternal.ScreenCaptureListener captureListener =
                new ScreenCaptureInternal.ScreenCaptureListener((buffer, status) -> {});

        transaction.takeScreenshot(captureArgs, captureListener);
        transaction.close();
    }

    @Test
    public void testTransactionTakeScreenshot_layer() {
        // We are just exercising the API here. Validating the actual screenshot
        // functionality is done in the native tests.
        SurfaceControl.Transaction transaction = new SurfaceControl.Transaction();
        SurfaceControl layer = new SurfaceControl.Builder().setName("layer").build();
        ScreenCaptureInternal.LayerCaptureArgs captureArgs =
                new ScreenCaptureInternal.LayerCaptureArgs.Builder(layer).build();
        ScreenCaptureInternal.ScreenCaptureListener captureListener =
                new ScreenCaptureInternal.ScreenCaptureListener((buffer, status) -> {});

        transaction.takeScreenshot(captureArgs, captureListener);
        transaction.close();
        layer.release();
    }

    @Test
    @RequiresFlagsEnabled(com.android.window.flags.Flags.FLAG_VERIFIED_TRANSPARENT_REGION_FOR_TPL)
    public void testSetSurfaceControlsToVerifyTransparency() {
        SurfaceControl source = new SurfaceControl.Builder().setName("source").build();
        SurfaceControl target = new SurfaceControl.Builder().setName("target").build();
        try {
            new SurfaceControl.Transaction()
                    .setSurfaceControlsToVerifyTransparency(source,
                            java.util.List.of(
                                    new SurfaceControl.TransparencyVerificationRequest(
                                            target, true)))
                    .apply();
        } finally {
            source.release();
            target.release();
        }
    }

    @Test
    @RequiresFlagsEnabled(com.android.window.flags.Flags.FLAG_VERIFIED_TRANSPARENT_REGION_FOR_TPL)
    public void testSetSurfaceControlsToVerifyTransparency_multipleRequests() {
        SurfaceControl source = new SurfaceControl.Builder().setName("source").build();
        SurfaceControl target1 = new SurfaceControl.Builder().setName("target1").build();
        SurfaceControl target2 = new SurfaceControl.Builder().setName("target2").build();
        try {
            new SurfaceControl.Transaction()
                    .setSurfaceControlsToVerifyTransparency(source,
                            java.util.List.of(
                                    new SurfaceControl.TransparencyVerificationRequest(
                                            target1, false),
                                    new SurfaceControl.TransparencyVerificationRequest(
                                            target2, true)))
                    .apply();
        } finally {
            source.release();
            target1.release();
            target2.release();
        }
    }

    @Test
    @RequiresFlagsDisabled(com.android.window.flags.Flags.FLAG_VERIFIED_TRANSPARENT_REGION_FOR_TPL)
    public void testSetSurfaceControlsToVerifyTransparency_flagDisabled() {
        SurfaceControl source = new SurfaceControl.Builder().setName("source").build();
        SurfaceControl target = new SurfaceControl.Builder().setName("target").build();
        try {
            new SurfaceControl.Transaction()
                    .setSurfaceControlsToVerifyTransparency(source,
                            java.util.List.of(
                                    new SurfaceControl.TransparencyVerificationRequest(
                                            target, true)))
                    .apply();
        } finally {
            source.release();
            target.release();
        }
    }

    @Test
    public void testTransparencyVerificationRequest_equalsAndHashCode() {
        SurfaceControl target1 = new SurfaceControl.Builder().setName("target1").build();
        SurfaceControl target2 = new SurfaceControl.Builder().setName("target2").build();
        try {
            SurfaceControl.TransparencyVerificationRequest req1 =
                    new SurfaceControl.TransparencyVerificationRequest(target1, true);
            SurfaceControl.TransparencyVerificationRequest req1Copy =
                    new SurfaceControl.TransparencyVerificationRequest(target1, true);
            SurfaceControl.TransparencyVerificationRequest req1NoDispatch =
                    new SurfaceControl.TransparencyVerificationRequest(target1, false);
            SurfaceControl.TransparencyVerificationRequest req2 =
                    new SurfaceControl.TransparencyVerificationRequest(target2, true);

            assertEquals(req1, req1Copy);
            assertEquals(req1.hashCode(), req1Copy.hashCode());
            assertEquals(target1, req1.getTarget());
            assertTrue(req1.isDispatchInput());
            assertFalse(req1NoDispatch.isDispatchInput());

            assertNotEquals(req1, req1NoDispatch);
            assertNotEquals(req1, req2);
            assertNotEquals(req1, null);
        } finally {
            target1.release();
            target2.release();
        }
    }

    @Test
    public void testIsGraphiteEnabled() {
        // Verify that the flag is consistent and exercise the API.
        boolean enabled1 = SurfaceControl.isGraphiteEnabled();
        boolean enabled2 = SurfaceControl.isGraphiteEnabled();
        assertEquals(enabled1, enabled2);
    }
}
