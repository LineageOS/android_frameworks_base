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

package android.agenticon;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.Parcel;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AgentTaskOutcomeTest {

    @Test
    public void testGetters_emptyResult() {
        AgentTaskOutcome outcome = new AgentTaskOutcome.Builder()
                .setStateChanged(false)
                .setEventShown(false)
                .build();
        assertFalse(outcome.isStateChanged());
        assertFalse(outcome.isEventShown());
    }

    @Test
    public void testGetters_stateChangedOnly() {
        AgentTaskOutcome outcome = new AgentTaskOutcome.Builder()
                .setStateChanged(true)
                .setEventShown(false)
                .build();
        assertTrue(outcome.isStateChanged());
        assertFalse(outcome.isEventShown());
    }

    @Test
    public void testGetters_eventShownOnly() {
        AgentTaskOutcome outcome = new AgentTaskOutcome.Builder()
                .setStateChanged(false)
                .setEventShown(true)
                .build();
        assertFalse(outcome.isStateChanged());
        assertTrue(outcome.isEventShown());
    }

    @Test
    public void testGetters_bothFlags() {
        AgentTaskOutcome outcome = new AgentTaskOutcome.Builder()
                .setStateChanged(true)
                .setEventShown(true)
                .build();
        assertTrue(outcome.isStateChanged());
        assertTrue(outcome.isEventShown());
    }

    @Test
    public void testParcelable() {
        AgentTaskOutcome outcome = new AgentTaskOutcome.Builder()
                .setStateChanged(true)
                .setEventShown(true)
                .build();

        Parcel parcel = Parcel.obtain();
        outcome.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AgentTaskOutcome fromParcel = AgentTaskOutcome.CREATOR.createFromParcel(parcel);

        assertTrue(fromParcel.isStateChanged());
        assertTrue(fromParcel.isEventShown());
        parcel.recycle();
    }
}
