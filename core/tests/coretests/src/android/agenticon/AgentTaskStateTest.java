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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Parcel;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class AgentTaskStateTest {

    private Context mContext;
    private Icon mIcon;
    private PendingIntent mActivityPendingIntent;
    private PendingIntent mBroadcastPendingIntent;

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getTargetContext();
        mIcon = Icon.createWithResource(mContext, android.R.drawable.ic_menu_add);

        Intent intent = new Intent();
        mActivityPendingIntent = PendingIntent.getActivity(mContext, 0, intent,
                PendingIntent.FLAG_IMMUTABLE);
        mBroadcastPendingIntent = PendingIntent.getBroadcast(mContext, 0, intent,
                PendingIntent.FLAG_IMMUTABLE);
    }

    @Test
    public void testBuilder_validActivityPendingIntent_succeeds() {
        AgentTaskState state = new AgentTaskState.Builder(mIcon, "test",
                mActivityPendingIntent).build();
        assertNotNull(state);
        assertEquals(mActivityPendingIntent, state.getClickAction());
    }

    @Test
    public void testBuilder_invalidBroadcastPendingIntent_throwsException() {
        assertThrows(IllegalArgumentException.class, () -> {
            new AgentTaskState.Builder(mIcon, "test", mBroadcastPendingIntent);
        });
    }

    @Test
    public void testBuilder_setClickAction_validActivity_succeeds() {
        AgentTaskState.Builder builder = new AgentTaskState.Builder(mIcon, "test",
                mActivityPendingIntent);
        builder.setClickAction(mActivityPendingIntent);
    }

    @Test
    public void testBuilder_setClickAction_invalidBroadcast_throwsException() {
        AgentTaskState.Builder builder = new AgentTaskState.Builder(mIcon, "test",
                mActivityPendingIntent);
        assertThrows(IllegalArgumentException.class, () -> {
            builder.setClickAction(mBroadcastPendingIntent);
        });
    }

    @Test
    public void testParcelable() {
        AgentTaskState state = new AgentTaskState.Builder(mIcon, "test",
                mActivityPendingIntent).setShouldInterruptPreviousAnimation(true).build();

        Parcel parcel = Parcel.obtain();
        state.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AgentTaskState fromParcel = AgentTaskState.CREATOR.createFromParcel(parcel);

        assertEquals("test", fromParcel.getContentDescription().toString());
        assertTrue(fromParcel.shouldInterruptPreviousAnimation());
        assertEquals(mActivityPendingIntent, fromParcel.getClickAction());
        parcel.recycle();
    }

    @Test
    public void testLargeBitmap_scaledDown() {
        int maxSize = AgentTaskUpdate.MAX_ICON_SIZE_PX;
        int ratio = 8; // MAX_ICON_SIZE_PX is a multiple of 8, so there won't be rounding
        Icon largeIcon = Icon.createWithBitmap(
                Bitmap.createBitmap(maxSize * ratio, maxSize, Bitmap.Config.ARGB_8888)
        );

        AgentTaskState state =
                new AgentTaskState.Builder(largeIcon, "test", mActivityPendingIntent)
                .build();
        Bitmap scaledBitmap = state.getIcon().getBitmap();
        assertTrue(scaledBitmap.getWidth() <= maxSize);
        assertTrue(scaledBitmap.getHeight() <= maxSize);
        assertEquals(ratio, scaledBitmap.getWidth() / scaledBitmap.getHeight());
    }

    @Test
    public void testAllIconsAreChecked() {
        Icon icon = Icon.createWithResource(mContext, android.R.drawable.alert_dark_frame);

        AgentTaskState state = new AgentTaskState.Builder(icon, "", mActivityPendingIntent)
                .build();

        IconConsumer consumer = new IconConsumer();
        state.checkPermissionForIcons(consumer);

        assertThat(consumer.mAccepted).containsExactly(icon);
    }
}
