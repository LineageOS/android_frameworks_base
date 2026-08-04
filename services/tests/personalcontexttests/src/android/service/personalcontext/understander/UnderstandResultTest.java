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

package android.service.personalcontext.understander;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mock;

import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.embedded.InsightVisualizerSession;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Collections;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class UnderstandResultTest {

    @Test
    public void testSetVisualizerSession_destinationRequested_setsSessionSuccessfully() {
        final UnderstandRequest request =
                new UnderstandRequest(
                        Collections.emptySet(), PersonalContextManager.DESTINATION_EMBEDDED, null);
        final UnderstandResult result = new UnderstandResult(request);
        final InsightVisualizerSession mockSession = mock(InsightVisualizerSession.class);

        result.setVisualizerSession(mockSession);
        assertThat(result.getVisualizerSession()).isSameInstanceAs(mockSession);
    }

    @Test
    public void testSetVisualizerSession_destinationNotRequested_throwsException() {
        final UnderstandRequest request =
                new UnderstandRequest(
                        Collections.emptySet(),
                        PersonalContextManager.DESTINATION_NOTIFICATION,
                        null);
        final UnderstandResult result = new UnderstandResult(request);
        final InsightVisualizerSession mockSession = mock(InsightVisualizerSession.class);

        assertThrows(
                IllegalArgumentException.class, () -> result.setVisualizerSession(mockSession));
    }
}
