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

package android.hardware.camera2;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import android.os.BadParcelableException;
import android.os.Parcel;
import android.view.Surface;

import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@SmallTest
@RunWith(JUnit4.class)
/** Tests for {@link CaptureRequest} class. */
@android.platform.test.annotations.DisabledOnRavenwood
public class CaptureRequestTest {
    @Test
    public void createFromParcel_withDuplicatePhysicalCameraIds_throwsRuntimeException() {
        Parcel parcel = Parcel.obtain();
        try {
            parcel.writeInt(3); // physicalCameraCount
            parcel.writeString("0"); // mLogicalCameraId
            parcel.writeInt(0); // mLogicalCameraSettings (empty CameraMetadataNative)
            parcel.writeString("1"); // physicalId [1]
            parcel.writeInt(0); // physicalCameraSettings [1]
            parcel.writeString("1"); // physicalId [2] is duplicate of physicalId [1]
            parcel.writeInt(0); // physicalCameraSettings [2]
            parcel.writeInt(0); // mIsReprocess = false
            parcel.writeParcelableArray(new Surface[0], 0); // mSurfaceSet
            parcel.writeInt(0); // streamSurfaceSize = 0
            parcel.writeInt(0); // hasUserTagStr = false
            parcel.setDataPosition(0);

            assertThrows(BadParcelableException.class,
                    () -> CaptureRequest.CREATOR.createFromParcel(parcel));
        } finally {
            parcel.recycle();
        }
    }
}
