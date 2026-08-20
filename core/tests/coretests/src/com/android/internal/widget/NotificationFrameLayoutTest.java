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

package com.android.internal.widget;

import static com.google.common.truth.Truth.assertThat;

import android.app.Flags;
import android.content.Context;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;

@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class NotificationFrameLayoutTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private Context mContext;
    private NotificationFrameLayout mView;

    @Before
    public void setup() {
        mContext = ApplicationProvider.getApplicationContext();
        mView = new NotificationFrameLayout(mContext);
    }

    private TextView mockView(String text) {
        TextView view = new TextView(mContext) {
            @Override
            public boolean includeForAccessibility() {
                return true;
            }
        };
        view.setText(text);
        return view;
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_EXPANDED_NOTIFICATION_A11Y_TRAVERSAL)
    public void addChildrenForAccessibility_flagEnabled_addsInDeclarationOrder() {
        // Place view2 spatially above view1.
        TextView view1 = mockView("View 1");
        view1.layout(0, 100, 100, 200);
        TextView view2 = mockView("View 2");
        view2.layout(0, 0, 100, 100);

        // Add in declaration order.
        mView.addView(view1);
        mView.addView(view2);

        ArrayList<View> outChildren = new ArrayList<>();
        mView.addChildrenForAccessibility(outChildren);

        // Should sort in declaration order.
        assertThat(outChildren).containsExactly(view1, view2).inOrder();
    }

    @Test
    @DisableFlags(Flags.FLAG_FIX_EXPANDED_NOTIFICATION_A11Y_TRAVERSAL)
    public void addChildrenForAccessibility_flagDisabled_addsInSpatialOrder() {
        // Place view2 spatially above view1.
        TextView view1 = mockView("View 1");
        view1.layout(0, 100, 100, 200);
        TextView view2 = mockView("View 2");
        view2.layout(0, 0, 100, 100);

        // Add in declaration order.
        mView.addView(view1);
        mView.addView(view2);

        ArrayList<View> outChildren = new ArrayList<>();
        mView.addChildrenForAccessibility(outChildren);

        // Should sort in spatial order (top-to-bottom).
        assertThat(outChildren).containsExactly(view2, view1).inOrder();
    }
}
