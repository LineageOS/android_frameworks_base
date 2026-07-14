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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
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

@RunWith(AndroidJUnit4.class)
@SmallTest
public class AgentTaskEventExtraContentTest {

    private Context mContext;

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getTargetContext();
    }

    @Test
    public void testLargeBitmap_scaledDown() {
        int maxSize = AgentTaskUpdate.MAX_ICON_SIZE_PX;
        // MAX_ICON_SIZE_PX is a multiple of 8, so there won't be rounding
        int ratioIcon = 4;
        Icon largeLeadingIcon = Icon.createWithBitmap(
                Bitmap.createBitmap(maxSize * ratioIcon, maxSize, Bitmap.Config.ARGB_8888)
        );
        Icon largeTrailingIcon = Icon.createWithBitmap(
                Bitmap.createBitmap(maxSize * ratioIcon, maxSize, Bitmap.Config.ARGB_8888)
        );


        AgentTaskEvent.ExtraContent event = new AgentTaskEvent.ExtraContent.Builder("test")
                .setLeadingIcons(List.of(largeLeadingIcon))
                .setTrailingIcons(List.of(largeTrailingIcon))
                .build();

        Bitmap scaledLeadingIconBitmap = event.getLeadingIcons().getFirst().getBitmap();
        assertTrue(scaledLeadingIconBitmap.getWidth() <= maxSize);
        assertTrue(scaledLeadingIconBitmap.getHeight() <= maxSize);
        assertEquals(ratioIcon,
                scaledLeadingIconBitmap.getWidth() / scaledLeadingIconBitmap.getHeight());

        Bitmap scaledTrailingIconBitmap = event.getLeadingIcons().getFirst().getBitmap();
        assertTrue(scaledTrailingIconBitmap.getWidth() <= maxSize);
        assertTrue(scaledTrailingIconBitmap.getHeight() <= maxSize);
        assertEquals(ratioIcon,
                scaledTrailingIconBitmap.getWidth() / scaledTrailingIconBitmap.getHeight());
    }

    @Test
    public void testAllIconsAreChecked() {
        Icon leadingIcon = Icon.createWithResource(mContext, android.R.drawable.alert_dark_frame);
        Icon trailingIcon = Icon.createWithResource(mContext, android.R.drawable.alert_light_frame);

        AgentTaskEvent.ExtraContent event = new AgentTaskEvent.ExtraContent.Builder("test")
                .setLeadingIcons(List.of(leadingIcon))
                .setTrailingIcons(List.of(trailingIcon))
                .build();

        IconConsumer consumer = new IconConsumer();
        event.checkPermissionForIcons(consumer);

        assertThat(consumer.mAccepted).containsExactly(leadingIcon, trailingIcon);
    }

    @Test
    public void testBadParcel_nullIconInList() {
        Parcel parcel = Parcel.obtain();
        TextUtils.writeToParcel("test", parcel, 0); // text
        ArrayList<Icon> leadingIcons = new ArrayList<>();
        leadingIcons.add(null);
        parcel.writeTypedList(leadingIcons, 0); // leading icons
        ArrayList<Icon> trailingIcons = new ArrayList<>();
        parcel.writeTypedList(trailingIcons, 0); // trailing icons

        parcel.setDataPosition(0);
        assertThrows(
                NullPointerException.class,
                () -> AgentTaskEvent.ExtraContent.CREATOR.createFromParcel(parcel)
        );

        parcel.recycle();
    }
}
