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

package android.view.inputmethod;

import static com.google.common.truth.Truth.assertThat;

import android.os.Parcel;
import android.platform.test.annotations.Presubmit;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class ExtractedTextRequestTest {
    @Test
    public void testWriteToParcel() {
        ExtractedTextRequest original = new ExtractedTextRequest();
        original.token = 100;
        original.flags = InputConnection.GET_TEXT_WITH_STYLES;
        original.hintMaxLines = 5;
        original.hintMaxChars = 50;

        ExtractedTextRequest restored = cloneViaParcel(original);

        assertThat(restored.token).isEqualTo(original.token);
        assertThat(restored.flags).isEqualTo(original.flags);
        assertThat(restored.hintMaxLines).isEqualTo(original.hintMaxLines);
        assertThat(restored.hintMaxChars).isEqualTo(original.hintMaxChars);
    }

    private static ExtractedTextRequest cloneViaParcel(ExtractedTextRequest src) {
        Parcel parcel = Parcel.obtain();
        try {
            src.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return ExtractedTextRequest.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }
}
