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

import android.annotation.NonNull;
import android.os.Bundle;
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
public class BundleHintTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_HINT_SERIALIZATION_BY_PARCEL);
    }

    @NonNull
    private static final String BUNDLE_TYPE = BundleHintTest.class.getCanonicalName();

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public BundleHintTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testBundleHintParcelUnparcel() {
        final int inputValue = 1234;
        final String dataKey = "test-key";
        final Bundle data = new Bundle();
        data.putInt(dataKey, inputValue);

        final BundleHint hint = new BundleHint.Builder().setHintTypeName(BUNDLE_TYPE)
                .setDataBundle(data)
                .build();

        final ContextHint outputHint = assertParcelUnparcel(hint);
        assertThat(outputHint).isInstanceOf(BundleHint.class);
        assertThat(outputHint.getHintTypeName()).isEqualTo(BUNDLE_TYPE);
        final int outputValue = ((BundleHint) outputHint).getDataBundle().getInt(dataKey);

        assertThat(outputValue).isEqualTo(inputValue);
    }
}
