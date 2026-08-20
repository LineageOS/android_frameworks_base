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

package android.app.personalcontext.hint;

import static android.app.personalcontext.hint.ContextHintTestUtils.assertParcelUnparcel;

import static com.google.common.truth.Truth.assertThat;

import android.app.Person;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;

import androidx.test.filters.SmallTest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.util.List;
import java.util.Set;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(Parameterized.class)
public class CallHintTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_HINT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public CallHintTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testCallHint_participants() {
        final String address = "tel:123-456-7890";
        final Set<Person> participants =
                Set.of(new Person.Builder().setName("Tom Brown").setUri(address).build());
        final CallHint hint = new CallHint(CallHint.MODALITY_AUDIO, participants);

        final CallHint outputHint = (CallHint) assertParcelUnparcel(hint);
        assertThat(outputHint).isEqualTo(hint);

        assertThat(outputHint.getParticipants()).isEqualTo(participants);

        final Person participant = outputHint.getParticipants().stream().findFirst().get();
        assertThat(participant.getUri()).isEqualTo(address);
    }

    @Test
    public void testCallHint_modality() {
        final int modality = CallHint.MODALITY_VIDEO;
        final Set<Person> participants = Set.of(new Person.Builder().setName("Tom Brown").build());
        final CallHint hint = new CallHint(modality, participants);

        final CallHint outputHint = (CallHint) assertParcelUnparcel(hint);
        assertThat(outputHint).isEqualTo(hint);

        assertThat(outputHint.getModality()).isEqualTo(modality);
    }
}
