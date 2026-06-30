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
public class AgentTaskEventTest {

    private Context mContext;
    private PendingIntent mActivityPendingIntent;
    private PendingIntent mBroadcastPendingIntent;

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getTargetContext();
        Intent intent = new Intent();
        mActivityPendingIntent = PendingIntent.getActivity(mContext, 0, intent,
                PendingIntent.FLAG_IMMUTABLE);
        mBroadcastPendingIntent = PendingIntent.getBroadcast(mContext, 0, intent,
                PendingIntent.FLAG_IMMUTABLE);
    }

    @Test
    public void testBuilder_validActivityPendingIntent_succeeds() {
        AgentTaskEvent event = new AgentTaskEvent.Builder("test", mActivityPendingIntent).build();
        assertNotNull(event);
        assertEquals(mActivityPendingIntent, event.getClickAction());
    }

    @Test
    public void testBuilder_invalidBroadcastPendingIntent_throwsException() {
        assertThrows(IllegalArgumentException.class, () -> {
            new AgentTaskEvent.Builder("test", mBroadcastPendingIntent);
        });
    }

    @Test
    public void testBuilder_setClickAction_validActivity_succeeds() {
        AgentTaskEvent.Builder builder = new AgentTaskEvent.Builder("test", mActivityPendingIntent);
        builder.setClickAction(mActivityPendingIntent);
    }

    @Test
    public void testBuilder_setClickAction_invalidBroadcast_throwsException() {
        AgentTaskEvent.Builder builder = new AgentTaskEvent.Builder("test", mActivityPendingIntent);
        assertThrows(IllegalArgumentException.class, () -> {
            builder.setClickAction(mBroadcastPendingIntent);
        });
    }

    @Test
    public void testParcelable() {
        AgentTaskEvent event = new AgentTaskEvent.Builder("test", mActivityPendingIntent).build();

        Parcel parcel = Parcel.obtain();
        event.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AgentTaskEvent fromParcel = AgentTaskEvent.CREATOR.createFromParcel(parcel);

        assertEquals("test", fromParcel.getText().toString());
        assertEquals(mActivityPendingIntent, fromParcel.getClickAction());
        parcel.recycle();
    }

    @Test
    public void testLargeBitmap_scaledDown() {
        int maxSize = AgentTaskUpdate.MAX_ICON_SIZE_PX;
        int ratioBackground = 8; // MAX_ICON_SIZE_PX is a multiple of 8, so there won't be rounding
        int ratioIcon = 4;
        Icon largeIconBackground = Icon.createWithBitmap(
                Bitmap.createBitmap(maxSize * ratioBackground, maxSize, Bitmap.Config.ARGB_8888)
        );
        Icon largeIcon = Icon.createWithBitmap(
                Bitmap.createBitmap(maxSize * ratioIcon, maxSize, Bitmap.Config.ARGB_8888)
        );

        AgentTaskEvent event = new AgentTaskEvent.Builder("test", mActivityPendingIntent)
                .setIcon(largeIcon)
                .setTextBackground(largeIconBackground)
                .build();

        Bitmap scaledBackgroundBitmap = event.getTextBackground().getBitmap();
        assertTrue(scaledBackgroundBitmap.getWidth() <= maxSize);
        assertTrue(scaledBackgroundBitmap.getHeight() <= maxSize);
        assertEquals(
                ratioBackground,
                scaledBackgroundBitmap.getWidth() / scaledBackgroundBitmap.getHeight()
        );

        Bitmap scaledIconBitmap = event.getIcon().getBitmap();
        assertTrue(scaledIconBitmap.getWidth() <= maxSize);
        assertTrue(scaledIconBitmap.getHeight() <= maxSize);
        assertEquals(ratioIcon, scaledIconBitmap.getWidth() / scaledIconBitmap.getHeight());
    }

    @Test
    public void testAllIconsAreChecked() {
        Icon backgroundIcon = Icon.createWithResource(mContext, android.R.drawable.btn_plus);
        Icon sideIcon = Icon.createWithResource(mContext, android.R.drawable.alert_dark_frame);

        AgentTaskEvent event = new AgentTaskEvent.Builder("test", mActivityPendingIntent)
                .setTextBackground(backgroundIcon)
                .setIcon(sideIcon)
                .build();

        IconConsumer consumer = new IconConsumer();
        event.checkPermissionForIcons(consumer);

        assertThat(consumer.mAccepted).containsExactly(backgroundIcon, sideIcon);
    }
}
