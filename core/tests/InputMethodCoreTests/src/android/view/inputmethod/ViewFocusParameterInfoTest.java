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

import static org.junit.Assume.assumeTrue;

import android.platform.test.annotations.Presubmit;
import android.platform.test.ravenwood.RavenwoodRule;
import android.view.WindowManager;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.internal.inputmethod.StartInputFlags;
import com.android.internal.inputmethod.StartInputReason;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@Presubmit
@RunWith(AndroidJUnit4.class)
public class ViewFocusParameterInfoTest {

    private static final int DEFAULT_START_INPUT_FLAGS =
            StartInputFlags.VIEW_HAS_FOCUS | StartInputFlags.IS_TEXT_EDITOR;
    private static final int DEFAULT_START_INPUT_REASON =
            StartInputReason.WINDOW_FOCUS_GAIN;
    private static final int DEFAULT_SOFT_INPUT_MODE =
            WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE;
    private static final int DEFAULT_WINDOW_FLAGS =
            WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;

    @Test
    public void testSameAs_sameInstance() {
        // This test won't pass on ART because of hidden API check.
        // (Can't access packege private methods in the framework.)
        assumeTrue(RavenwoodRule.isOnRavenwood());

        EditorInfo editorInfo = new EditorInfo();
        editorInfo.inputType = EditorInfo.TYPE_CLASS_TEXT;

        ViewFocusParameterInfo info = new ViewFocusParameterInfo(
                editorInfo,
                DEFAULT_START_INPUT_FLAGS,
                DEFAULT_START_INPUT_REASON,
                DEFAULT_SOFT_INPUT_MODE,
                DEFAULT_WINDOW_FLAGS);

        assertThat(info.sameAs(
                editorInfo,
                DEFAULT_START_INPUT_FLAGS,
                DEFAULT_START_INPUT_REASON,
                DEFAULT_SOFT_INPUT_MODE,
                DEFAULT_WINDOW_FLAGS)).isTrue();
    }
}
