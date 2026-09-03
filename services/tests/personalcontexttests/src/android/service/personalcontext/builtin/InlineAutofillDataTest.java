/*
 * Copyright 2026 The Android Open Source Project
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

package android.service.personalcontext.builtin;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.os.Bundle;
import android.os.UserHandle;
import android.service.personalcontext.ParcelUtils;
import android.util.Size;
import android.view.autofill.AutofillId;
import android.view.inputmethod.InlineSuggestionsRequest;
import android.widget.inline.InlinePresentationSpec;

import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

import java.util.List;

@SmallTest
@RunWith(JUnit4.class)
public class InlineAutofillDataTest {

    private static final int SESSION_ID = 42;
    private static final AutofillId FOCUSED_ID = new AutofillId(123);
    private static final UserHandle USER_HANDLE = UserHandle.of(10);

    private static final InlinePresentationSpec SPEC =
            new InlinePresentationSpec.Builder(new Size(100, 100), new Size(100, 100))
                    .setStyle(new Bundle())
                    .build();

    private static final InlineSuggestionsRequest REQUEST =
            new InlineSuggestionsRequest.Builder(List.of(SPEC)).build();

    @Test
    public void testGetters() {
        InlineAutofillData data =
                new InlineAutofillData(REQUEST, SESSION_ID, FOCUSED_ID, USER_HANDLE);

        assertThat(data.getInlineSuggestionsRequest()).isEqualTo(REQUEST);
        assertThat(data.getSessionId()).isEqualTo(SESSION_ID);
        assertThat(data.getFocusedId()).isEqualTo(FOCUSED_ID);
        assertThat(data.getUserHandle()).isEqualTo(USER_HANDLE);
        assertThat(data.describeContents()).isEqualTo(0);
    }

    @Test
    public void testParcelUnparcel() {
        InlineAutofillData data =
                new InlineAutofillData(REQUEST, SESSION_ID, FOCUSED_ID, USER_HANDLE);

        InlineAutofillData unparceled = ParcelUtils.roundTripThroughParcel(data);

        assertThat(unparceled).isNotNull();
        assertThat(unparceled.getSessionId()).isEqualTo(SESSION_ID);
        assertThat(unparceled.getFocusedId()).isEqualTo(FOCUSED_ID);
        assertThat(unparceled.getUserHandle()).isEqualTo(USER_HANDLE);
        assertThat(unparceled.getInlineSuggestionsRequest()).isNotNull();
    }

    @Test
    public void testCreatorNewArray() {
        InlineAutofillData[] array = InlineAutofillData.CREATOR.newArray(3);
        assertThat(array).isNotNull();
        assertThat(array).hasLength(3);
    }

    @Test
    public void testNullChecks() {
        assertThrows(
                NullPointerException.class,
                () -> new InlineAutofillData(null, SESSION_ID, FOCUSED_ID, USER_HANDLE));
        assertThrows(
                NullPointerException.class,
                () -> new InlineAutofillData(REQUEST, SESSION_ID, null, USER_HANDLE));
        assertThrows(
                NullPointerException.class,
                () -> new InlineAutofillData(REQUEST, SESSION_ID, FOCUSED_ID, null));
    }
}
