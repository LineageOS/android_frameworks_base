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

package android.app.personalcontext.insight;

import static com.google.common.truth.Truth.assertThat;

import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(Parameterized.class)
public class NoResultInsightTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_INSIGHT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public NoResultInsightTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testParcelUnparcel() {
        final NoResultInsight originalInsight = new NoResultInsight.Builder().build();

        ContextInsight outputInsight =
                ContextInsightTestUtils.assertParcelUnparcel(originalInsight);

        assertThat(outputInsight).isInstanceOf(NoResultInsight.class);
        assertThat(outputInsight).isEqualTo(originalInsight);
        assertThat(outputInsight.hashCode()).isEqualTo(originalInsight.hashCode());
    }
}
