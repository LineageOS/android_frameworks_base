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

import static com.google.common.truth.Truth.assertThat;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class AgentTaskUpdateTest {

    private Context mContext = InstrumentationRegistry.getTargetContext();
    private PendingIntent mActivityPendingIntent =
            PendingIntent.getActivity(mContext, 0, new Intent(), PendingIntent.FLAG_IMMUTABLE);

    // TODO(b/529743196): Write reflection tests to prevent new fields being forgotten
    @Test
    public void testStateAndEventCalledForIconCheck() {
        Icon backgroundIcon = Icon.createWithResource(mContext, android.R.drawable.btn_plus);
        Icon sideIcon = Icon.createWithResource(mContext, android.R.drawable.alert_dark_frame);
        AgentTaskEvent event = new AgentTaskEvent.Builder("test", mActivityPendingIntent)
                .setTextBackground(backgroundIcon)
                .setIcon(sideIcon)
                .build();

        Icon icon = Icon.createWithResource(mContext, android.R.drawable.alert_dark_frame);
        AgentTaskState state = new AgentTaskState.Builder(icon, "", mActivityPendingIntent)
                .build();

        IconConsumer consumer = new IconConsumer();

        AgentTaskUpdate update = new AgentTaskUpdate.Builder()
                .setAgentTaskState(state)
                .setAgentTaskEvent(event)
                .build();

        update.checkPermissionForIcons(consumer);

        assertThat(consumer.mAccepted).containsExactly(backgroundIcon, sideIcon, icon);
    }

    @Test
    public void testNullEvent_calledForIconCheck_noNPE() {
        Icon icon = Icon.createWithResource(mContext, android.R.drawable.alert_dark_frame);
        AgentTaskState state = new AgentTaskState.Builder(icon, "", mActivityPendingIntent)
                .build();

        AgentTaskUpdate update = new AgentTaskUpdate.Builder()
                .setAgentTaskState(state)
                .build();

        IconConsumer consumer = new IconConsumer();

        update.checkPermissionForIcons(consumer);

        assertThat(consumer.mAccepted).containsExactly(icon);
    }
}
