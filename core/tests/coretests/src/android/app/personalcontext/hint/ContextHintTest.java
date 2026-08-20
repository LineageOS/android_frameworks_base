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

import android.app.personalcontext.Token;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;

import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.time.Instant;
import java.util.List;
import java.util.Set;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(Parameterized.class)
public class ContextHintTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_HINT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public ContextHintTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    // Tests parceling and unparceling fields on the base ContextHint.
    @Test
    public void testContextHintParcelUnparcelTokensUnique() {
        Token tokenA = new Token();
        Token tokenB = new Token();

        final BundleHint hint = new BundleHint.Builder()
                .addToken(tokenA)
                .addToken(tokenA)
                .addToken(tokenA)
                .addToken(tokenB)
                .addToken(tokenB)
                .build();

        final ContextHint outputHint = assertParcelUnparcel(hint);

        assertThat(outputHint).isInstanceOf(BundleHint.class);
        assertThat(hint.getHintId()).isEqualTo(outputHint.getHintId());
        assertThat(hint.getTokens()).containsExactly(tokenA, tokenB);
        assertThat(hint.getCreationTime()).isGreaterThan(Instant.ofEpochMilli(0));
        assertThat(hint.getCreationTime().toEpochMilli())
                .isEqualTo(outputHint.getCreationTime().toEpochMilli());
        assertThat(hint.getCreationTimeMillis()).isGreaterThan(0L);
        assertThat(hint.getCreationTimeMillis())
                .isEqualTo(outputHint.getCreationTimeMillis());
    }

    // Tests parceling and unparceling fields on the base ContextHint.
    @Test
    public void testContextHintParcelUnparcelNoTokens() {
        final BundleHint hint = new BundleHint.Builder().build();

        final ContextHint outputHint = assertParcelUnparcel(hint);

        assertThat(outputHint).isInstanceOf(BundleHint.class);
        assertThat(hint.getHintId()).isEqualTo(outputHint.getHintId());
        assertThat(hint.getTokens()).isEmpty();
        assertThat(hint.getCreationTime()).isGreaterThan(Instant.ofEpochMilli(0));
        assertThat(hint.getCreationTime().toEpochMilli())
                .isEqualTo(outputHint.getCreationTime().toEpochMilli());
        assertThat(hint.getCreationTimeMillis()).isGreaterThan(0L);
        assertThat(hint.getCreationTimeMillis())
                .isEqualTo(outputHint.getCreationTimeMillis());
    }

    // Tests parceling and unparceling fields on the base ContextHint.
    @Test
    public void testContextHintPublishedData() {
        final String packageName = "a.b.c";
        final BundleHint hint1 = new BundleHint.Builder().build();
        final BundleHint hint2 = new BundleHint.Builder().build();

        final ContextHint outputHint = assertParcelUnparcel(hint1.attachPublisherInfo(
                packageName, Set.of(hint2), Set.of()));

        assertThat(outputHint).isInstanceOf(BundleHint.class);
        assertThat(hint1.getHintId()).isEqualTo(outputHint.getHintId());
        assertThat(outputHint.getPublishedTime()).isNotNull();
        assertThat(outputHint.getPublishedTimeMillis()).isGreaterThan(0L);
        assertThat(outputHint.getPublishingPackage()).isEqualTo(packageName);
        assertThat(outputHint.getAttributionHints()).containsExactly(hint2);
    }
}
