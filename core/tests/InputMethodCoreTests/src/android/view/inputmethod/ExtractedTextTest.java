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
public class ExtractedTextTest {

    @Test
    public void testWriteToParcel_withPlainText() {
        ExtractedText original = new ExtractedText();
        original.text = "Sample extracted text";
        original.startOffset = 10;
        original.partialStartOffset = -1;
        original.partialEndOffset = -1;
        original.selectionStart = 2;
        original.selectionEnd = 5;
        original.flags = ExtractedText.FLAG_SINGLE_LINE | ExtractedText.FLAG_SELECTING;
        original.hint = "Sample hint";

        ExtractedText restored = cloneViaParcel(original);

        assertThat(restored.text).isNotNull();
        assertThat(restored.text.toString()).isEqualTo(original.text.toString());
        assertThat(restored.startOffset).isEqualTo(original.startOffset);
        assertThat(restored.partialStartOffset).isEqualTo(original.partialStartOffset);
        assertThat(restored.partialEndOffset).isEqualTo(original.partialEndOffset);
        assertThat(restored.selectionStart).isEqualTo(original.selectionStart);
        assertThat(restored.selectionEnd).isEqualTo(original.selectionEnd);
        assertThat(restored.flags).isEqualTo(original.flags);
        assertThat(restored.hint).isNotNull();
        assertThat(restored.hint.toString()).isEqualTo(original.hint.toString());
    }

    private static ExtractedText cloneViaParcel(ExtractedText src) {
        Parcel parcel = Parcel.obtain();
        try {
            src.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            return ExtractedText.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }
    }
}
