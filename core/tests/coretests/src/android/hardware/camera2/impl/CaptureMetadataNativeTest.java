/*
 * Copyright (C) 2023 The Android Open Source Project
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

package android.hardware.camera2.impl;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.graphics.Path;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.LensShadingMap;
import android.util.Size;

import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.Arrays;

@SmallTest
@RunWith(JUnit4.class)
/** Tests for {@link CameraMetadataNative} class. */
@android.platform.test.annotations.DisabledOnRavenwood
public class CaptureMetadataNativeTest {

    @Test
    public void setLensShadingMap() {
        final Size s = new Size(10, 10);
        // 4 x rows x columns
        final float[] elements = new float[400];
        Arrays.fill(elements, 42);

        final LensShadingMap lensShadingMap =
                new LensShadingMap(elements, s.getHeight(), s.getWidth());
        CameraMetadataNative captureResults = new CameraMetadataNative();
        captureResults.set(CaptureResult.STATISTICS_LENS_SHADING_CORRECTION_MAP, lensShadingMap);

        final LensShadingMap output =
                captureResults.get(CaptureResult.STATISTICS_LENS_SHADING_CORRECTION_MAP);

        assertThat(output).isEqualTo(lensShadingMap);
    }

    @Test
    public void setSubjectSegmentationPathCorrectlyPopulatesRawData() {
        final Path path = new Path();
        path.moveTo(0, 0);
        path.lineTo(10, 10);
        path.quadTo(20, 20, 30, 30);
        path.close();

        final float[] expected = new float[] {
            0.f, 0.f, 0.f,               // MOVE 0, 0 (verb, x, y)
            1.f, 10.f, 10.f,             // LINE 10, 10 (verb, x, y)
            2.f, 20.f, 20.f, 30.f, 30.f, // QUAD 20,20, 30,30 (verb, ctrlX, ctrlY, endX, endY)
            5.f                          // CLOSE (verb)
        };

        CameraMetadataNative captureResults = new CameraMetadataNative();
        captureResults.set(CaptureResult.EXTENSION_SUBJECT_SEGMENTATION_PATH, path);

        // 1. Verify synthetic get works
        final Path output = captureResults.get(CaptureResult.EXTENSION_SUBJECT_SEGMENTATION_PATH);
        assertThat(output).isNotNull();

        // 2. Verify raw float array was correctly populated
        final float[] rawData = captureResults.get(
                CaptureResult.EXTENSION_SUBJECT_SEGMENTATION_PATH_DATA);
        assertThat(rawData).isNotNull();

        assertThat(rawData).isEqualTo(expected);
    }

    @Test
    public void getSubjectSegmentationPathWithInvalidRawDataVerbThrowsAssertionError() {
        final float[] invalidData = new float[] {
            99.f // Unknown verb
        };

        CameraMetadataNative captureResults = new CameraMetadataNative();
        captureResults.set(CaptureResult.EXTENSION_SUBJECT_SEGMENTATION_PATH_DATA, invalidData);

        assertThrows(AssertionError.class, () ->
                captureResults.get(CaptureResult.EXTENSION_SUBJECT_SEGMENTATION_PATH));
    }

    @Test
    public void getSubjectSegmentationPathWithInvalidRawDataFormatThrowsAssertionError() {
        final float[] invalidData = new float[] {
            0.f, 0.f, 0.f,               // MOVE 0, 0 (verb, x, y)
            1.f, 10.f, 10.f,             // LINE 10, 10 (verb, x, y)
            // QUAD verb comes after ctrlX (Expected VERB, but got 20.f)
            20.f, 2.f, 20.f, 30.f, 30.f,
            5.f                          // CLOSE (verb)
        };

        CameraMetadataNative captureResults = new CameraMetadataNative();
        captureResults.set(CaptureResult.EXTENSION_SUBJECT_SEGMENTATION_PATH_DATA, invalidData);

        assertThrows(AssertionError.class, () ->
                captureResults.get(CaptureResult.EXTENSION_SUBJECT_SEGMENTATION_PATH));
    }
}
