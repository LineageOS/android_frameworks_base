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

package android.app.personalcontext.hint;

import static android.app.personalcontext.hint.ContextHintTestUtils.assertParcelUnparcel;

import static com.google.common.truth.Truth.assertThat;

import android.content.ComponentName;
import android.graphics.Rect;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;

import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(Parameterized.class)
public class UserInputHintTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_HINT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public UserInputHintTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testUserInputHint_bundleUnbundle() {
        final UserInputText userInputText =
                new UserInputText.Builder()
                        .setText("hello")
                        .setViewNodeBoundingBox(new Rect(1, 2, 3, 4))
                        .setFieldType(UserInputText.FIELD_TYPE_SEARCH_BOX)
                        .setUserInputTextSource(UserInputText.USER_INPUT_TEXT_SOURCE_TYPED)
                        .build();
        final ComponentName componentName = new ComponentName("packageName", "activityName");
        final UserInputHint hint =
                new UserInputHint.Builder(userInputText)
                        .setSourceAppActivityComponentName(componentName)
                        .build();

        final UserInputHint outputHint = (UserInputHint) assertParcelUnparcel(hint);

        assertThat(outputHint).isNotNull();
        final UserInputText outputUserInputText = outputHint.getUserInputText();
        assertThat(outputUserInputText).isEqualTo(userInputText);
        assertThat(outputHint.getSourceAppActivityComponentName()).isEqualTo(componentName);
    }
}
