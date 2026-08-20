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

import java.time.Instant;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
@SmallTest
@RunWith(Parameterized.class)
public class RecentViewHintTest {
    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getFlags() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_HINT_SERIALIZATION_BY_PARCEL);
    }

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public RecentViewHintTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Test
    public void testRecentViewHint_bundleUnbundle() {
        final CapturedText capturedText =
                new CapturedText.Builder()
                        .setViewNodeText("text")
                        .setViewNodeDescription("description")
                        .setViewId("viewId")
                        .setViewNodeBoundingBox(new Rect(1, 2, 3, 4))
                        .setResourceId("resourceId")
                        .setViewNodeLastUpdated(Instant.ofEpochMilli(12345L))
                        .build();
        final ComponentName componentName = new ComponentName("packageName", "activityName");
        final RecentViewHint hint =
                new RecentViewHint.Builder()
                        .addCapturedText(capturedText)
                        .setLocusId("locusId")
                        .setSourceAppActivityComponentName(componentName)
                        .build();

        final RecentViewHint outputRecentViewHint = (RecentViewHint) assertParcelUnparcel(hint);

        assertThat(outputRecentViewHint).isNotNull();
        assertThat(outputRecentViewHint.getCapturedTexts()).containsExactly(capturedText);
        assertThat(outputRecentViewHint.getLocusId()).isEqualTo("locusId");
        assertThat(outputRecentViewHint.getSourceAppActivityComponentName())
                .isEqualTo(componentName);
        assertThat(outputRecentViewHint.getCapturedTexts().get(0).getViewNodeLastSeen()).isNull();
    }
}
