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

package com.android.internal.app;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import com.android.internal.R;

/**
 * Custom root container for the MediaRouteChooser dialog with consent disclosure.
 *
 * <p>Handles dynamic space-sharing between the device list / empty state and the pinned footer
 * during measurement.
 *
 * <ul>
 *   <li>In normal configurations (e.g. portrait phones, tablets), there is ample vertical space,
 *       so the bottom footer (consent disclosure and optional Settings button) wraps its content
 *       naturally without clipping or scrolling.
 *   <li>In height-constrained configurations (such as compact landscape or large accessibility font
 *       scaling up to 200%), the footer content could expand significantly and crowd out the
 *       device list.
 *   <li>If there is sufficient space for the unconstrained footer and at least a minimal readable
 *       list area (e.g. minListHeight = 64dp), the footer gets
 *       {@link ViewGroup.LayoutParams#WRAP_CONTENT}.
 *   <li>If available space is constrained such that the full footer would starve the list below
 *       minListHeight, the footer and list container split the remaining available space (50%
 *       each), ensuring both remain legible and independently scrollable.
 * </ul>
 */
public class MediaRouteChooserLayout extends LinearLayout {

    private static final int MIN_LIST_HEIGHT_DP = 64;

    public MediaRouteChooserLayout(Context context) {
        super(context);
    }

    public MediaRouteChooserLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public MediaRouteChooserLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public MediaRouteChooserLayout(
            Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        View bottomScrollView = findViewById(R.id.media_route_bottom_scroll);
        if (bottomScrollView instanceof ViewGroup bottomScrollGroup
                && bottomScrollGroup.getChildCount() > 0) {
            int heightMode = MeasureSpec.getMode(heightMeasureSpec);
            int totalHeight = MeasureSpec.getSize(heightMeasureSpec);

            if (heightMode != MeasureSpec.UNSPECIFIED && totalHeight > 0) {
                // Measure the footer child content unconstrained to determine its true natural
                // height.
                View footerContent = bottomScrollGroup.getChildAt(0);
                int width = MeasureSpec.getSize(widthMeasureSpec);
                int unconstrainedWidthSpec =
                        MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST);
                int unconstrainedHeightSpec =
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
                footerContent.measure(unconstrainedWidthSpec, unconstrainedHeightSpec);
                int footerNaturalHeight = footerContent.getMeasuredHeight();

                // Calculate available space excluding any visible top header elements
                // (such as the Share Cast group button).
                View headerView = findViewById(R.id.media_route_cast_to_others_button);
                int headerHeight = 0;
                if (headerView != null && headerView.getVisibility() != View.GONE) {
                    headerView.measure(unconstrainedWidthSpec, unconstrainedHeightSpec);
                    headerHeight = headerView.getMeasuredHeight();
                }

                int availableForContent = totalHeight - headerHeight;
                int minListHeight =
                        (int) (MIN_LIST_HEIGHT_DP * getResources().getDisplayMetrics().density);

                ViewGroup.LayoutParams lp = bottomScrollView.getLayoutParams();
                if (availableForContent - footerNaturalHeight >= minListHeight) {
                    // Ample space: let the footer wrap its natural content height.
                    // The weighted list container automatically receives all remaining space.
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                } else {
                    // Constrained space: split the available content space 50/50 so both the
                    // list and footer share equal room and remain independently scrollable.
                    lp.height = availableForContent / 2;
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
