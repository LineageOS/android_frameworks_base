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
import android.text.TextUtils;

import androidx.test.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

@android.platform.test.annotations.DisabledOnRavenwood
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
        AgentTaskEvent event = new AgentTaskEvent.Builder("test")
                .setClickAction(mActivityPendingIntent)
                .build();
        assertNotNull(event);
        assertEquals(mActivityPendingIntent, event.getClickAction());
    }

    @Test
    public void testBuilder_invalidBroadcastPendingIntent_throwsException() {
        assertThrows(IllegalArgumentException.class, () -> {
            new AgentTaskEvent.Builder("test")
                    .setClickAction(mBroadcastPendingIntent);
        });
    }

    @Test
    public void testParcelable() {
        AgentTaskEvent event = new AgentTaskEvent.Builder("test")
                .setClickAction(mActivityPendingIntent)
                .build();

        Parcel parcel = Parcel.obtain();
        event.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        AgentTaskEvent fromParcel = AgentTaskEvent.CREATOR.createFromParcel(parcel);

        assertEquals("test", fromParcel.getText().toString());
        assertEquals(mActivityPendingIntent, fromParcel.getClickAction());
        parcel.recycle();
    }

    @Test
    @Deprecated // Remove when API is removed
    public void testLargeBitmap_scaledDown_deprecated() {
        int maxSize = AgentTaskUpdate.MAX_ICON_SIZE_PX;
        int ratioBackground = 8; // MAX_ICON_SIZE_PX is a multiple of 8, so there won't be rounding
        int ratioIcon = 4;
        Icon largeIconBackground = Icon.createWithBitmap(
                Bitmap.createBitmap(maxSize * ratioBackground, maxSize, Bitmap.Config.ARGB_8888)
        );
        Icon largeIcon = Icon.createWithBitmap(
                Bitmap.createBitmap(maxSize * ratioIcon, maxSize, Bitmap.Config.ARGB_8888)
        );

        AgentTaskEvent event = new AgentTaskEvent.Builder("test")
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
    public void testLargeBitmap_scaledDown() {
        int maxSize = AgentTaskUpdate.MAX_ICON_SIZE_PX;
        int ratioBackground = 8; // MAX_ICON_SIZE_PX is a multiple of 8, so there won't be rounding
        int ratioIcon = 4;
        Icon largeIconBackground = Icon.createWithBitmap(
                Bitmap.createBitmap(maxSize * ratioBackground, maxSize, Bitmap.Config.ARGB_8888)
        );
        Icon largeLeadingIcon = Icon.createWithBitmap(
                Bitmap.createBitmap(maxSize * ratioIcon, maxSize, Bitmap.Config.ARGB_8888)
        );
        Icon largeTrailingIcon = Icon.createWithBitmap(
                Bitmap.createBitmap(maxSize * ratioIcon, maxSize, Bitmap.Config.ARGB_8888)
        );


        AgentTaskEvent event = new AgentTaskEvent.Builder("test")
                .setLeadingIcons(List.of(largeLeadingIcon))
                .setTrailingIcons(List.of(largeTrailingIcon))
                .setBackground(largeIconBackground)
                .build();

        Bitmap scaledBackgroundBitmap = event.getBackground().getBitmap();
        assertTrue(scaledBackgroundBitmap.getWidth() <= maxSize);
        assertTrue(scaledBackgroundBitmap.getHeight() <= maxSize);
        assertEquals(
                ratioBackground,
                scaledBackgroundBitmap.getWidth() / scaledBackgroundBitmap.getHeight()
        );

        Bitmap scaledLeadingIconBitmap = event.getLeadingIcons().getFirst().getBitmap();
        assertTrue(scaledLeadingIconBitmap.getWidth() <= maxSize);
        assertTrue(scaledLeadingIconBitmap.getHeight() <= maxSize);
        assertEquals(ratioIcon,
                scaledLeadingIconBitmap.getWidth() / scaledLeadingIconBitmap.getHeight());

        Bitmap scaledTrailingIconBitmap = event.getTrailingIcons().getFirst().getBitmap();
        assertTrue(scaledTrailingIconBitmap.getWidth() <= maxSize);
        assertTrue(scaledTrailingIconBitmap.getHeight() <= maxSize);
        assertEquals(ratioIcon,
                scaledTrailingIconBitmap.getWidth() / scaledTrailingIconBitmap.getHeight());
    }

    @Test
    @Deprecated // Remove when API is removed
    public void testAllIconsAreChecked_deprecated() {
        Icon backgroundIcon = Icon.createWithResource(mContext, android.R.drawable.btn_plus);
        Icon sideIcon = Icon.createWithResource(mContext, android.R.drawable.alert_dark_frame);

        AgentTaskEvent event = new AgentTaskEvent.Builder("test")
                .setTextBackground(backgroundIcon)
                .setIcon(sideIcon)
                .build();

        IconConsumer consumer = new IconConsumer();
        event.checkPermissionForIcons(consumer);

        assertThat(consumer.mAccepted).containsExactly(backgroundIcon, sideIcon);
    }

    @Test
    public void testAllIconsAreChecked() {
        Icon backgroundIcon = Icon.createWithResource(mContext, android.R.drawable.btn_plus);
        Icon leadingIcon = Icon.createWithResource(mContext, android.R.drawable.alert_dark_frame);
        Icon trailingIcon = Icon.createWithResource(mContext, android.R.drawable.alert_light_frame);

        AgentTaskEvent event = new AgentTaskEvent.Builder("test")
                .setBackground(backgroundIcon)
                .setLeadingIcons(List.of(leadingIcon))
                .setTrailingIcons(List.of(trailingIcon))
                .build();

        IconConsumer consumer = new IconConsumer();
        event.checkPermissionForIcons(consumer);

        assertThat(consumer.mAccepted).containsExactly(backgroundIcon, leadingIcon, trailingIcon);
    }

    @Test
    public void extraContentIconsAreChecked() {
        Icon leadingIcon = Icon.createWithResource(mContext, android.R.drawable.alert_dark_frame);
        Icon trailingIcon = Icon.createWithResource(mContext, android.R.drawable.alert_light_frame);

        AgentTaskEvent event = new AgentTaskEvent.Builder("test")
                .setExtraContent(new AgentTaskEvent.ExtraContent.Builder("ext")
                    .setLeadingIcons(List.of(leadingIcon))
                    .setTrailingIcons(List.of(trailingIcon))
                    .build()
                )
                .build();

        IconConsumer consumer = new IconConsumer();
        event.checkPermissionForIcons(consumer);

        assertThat(consumer.mAccepted).containsExactly(leadingIcon, trailingIcon);
    }

    @Test
    public void testBadParcel_nullIconInList() {
        Parcel parcel = Parcel.obtain();
        TextUtils.writeToParcel("test", parcel, 0); // text
        parcel.writeTypedObject(null, 0); // background
        ArrayList<Icon> leadingIcons = new ArrayList<>();
        leadingIcons.add(null);
        parcel.writeTypedList(leadingIcons, 0); // leading icons
        ArrayList<Icon> trailingIcons = new ArrayList<>();
        parcel.writeTypedList(trailingIcons, 0); // trailing icons
        parcel.writeTypedObject(null, 0); // click action
        TextUtils.writeToParcel("content_description", parcel, 0); // content description
        parcel.writeTypedObject(null, 0); // extra content

        parcel.setDataPosition(0);
        assertThrows(
                NullPointerException.class,
                () -> AgentTaskEvent.CREATOR.createFromParcel(parcel)
        );

        parcel.recycle();
    }
}
