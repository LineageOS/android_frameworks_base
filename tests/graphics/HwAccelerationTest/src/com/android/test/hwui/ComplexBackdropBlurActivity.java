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

package com.android.test.hwui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class ComplexBackdropBlurActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final ScrollView scrollView = new ScrollView(this);
        final FrameLayout innerFrame = new FrameLayout(this);
        final View backgroundView = new View(this);
        backgroundView.setBackgroundResource(R.drawable.robot_repeated);
        innerFrame.addView(backgroundView, ViewGroup.LayoutParams.MATCH_PARENT, 10000);
        scrollView.addView(innerFrame,
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        final FrameLayout contentView = new FrameLayout(this);
        contentView.addView(scrollView,
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);

        final FrameLayout testLayer = new FrameLayout(this);
        contentView.addView(testLayer,
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        // Case 1 View Structure:
        // [Parent 1: LAYER_TYPE_HARDWARE]
        //   └── [Child 1: BackdropFilter]
        //         └── [Grandchild 1: BackdropFilter]
        final FrameLayout parent1 = new FrameLayout(this);
        parent1.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        parent1.setBackgroundColor(Color.parseColor("#33FF0000"));

        BackdropBlurView child1 =
                new BackdropBlurView(this, "Drag Me");
        FrameLayout.LayoutParams lp1 = new FrameLayout.LayoutParams(400, 400);
        lp1.gravity = Gravity.CENTER;
        parent1.addView(child1, lp1);

        BackdropBlurView grandChild1 = new BackdropBlurView(this, "Grand\nChild");
        FrameLayout.LayoutParams gLp1 = new FrameLayout.LayoutParams(200, 200);
        gLp1.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        gLp1.bottomMargin = -50;
        gLp1.rightMargin = -50;
        child1.addView(grandChild1, gLp1);

        FrameLayout.LayoutParams pLp1 = new FrameLayout.LayoutParams(600, 600);
        pLp1.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        pLp1.topMargin = 150;
        testLayer.addView(parent1, pLp1);

        // Case 2 View Structure:
        // [Parent 2: LAYER_TYPE_HARDWARE]
        //   └── [Child 2: Alpha=0.9, LAYER_TYPE_NONE, hasOverlappingRendering=false]
        //         └── [Grandchild 2: BackdropFilter]
        final FrameLayout parent2 = new FrameLayout(this);
        parent2.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        parent2.setBackgroundColor(Color.parseColor("#330000FF")); // Tint blue to see bounds

        final FrameLayout child2 = new FrameLayout(this) {
            @Override
            public boolean hasOverlappingRendering() {
                return false;
            }
        };
        child2.setLayerType(View.LAYER_TYPE_NONE, null);
        child2.setAlpha(0.9f);

        BackdropBlurView grandChild2 =
                new BackdropBlurView(this, "Drag Me");
        FrameLayout.LayoutParams gLp2 = new FrameLayout.LayoutParams(400, 400);
        gLp2.gravity = Gravity.CENTER;
        child2.addView(grandChild2, gLp2);

        FrameLayout.LayoutParams lp2 = new FrameLayout.LayoutParams(500, 500);
        lp2.gravity = Gravity.CENTER;
        parent2.addView(child2, lp2);

        FrameLayout.LayoutParams pLp2 = new FrameLayout.LayoutParams(600, 600);
        pLp2.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        pLp2.topMargin = 900;
        testLayer.addView(parent2, pLp2);

        // Case 3 View Structure:
        // [Parent 3: LAYER_TYPE_HARDWARE]
        //   └── [Child 3: BackdropFilter]
        //         └── [Grandchild 3: LAYER_TYPE_HARDWARE]
        //               └── [Great-Grandchild 3: BackdropFilter]
        final FrameLayout parent3 = new FrameLayout(this);
        parent3.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        parent3.setBackgroundColor(Color.parseColor("#3300FF00"));

        BackdropBlurView child3 =
                new BackdropBlurView(this, "Drag Me");
        FrameLayout.LayoutParams lp3 = new FrameLayout.LayoutParams(450, 450);
        lp3.gravity = Gravity.CENTER;
        parent3.addView(child3, lp3);

        final FrameLayout grandChild3 = new FrameLayout(this);
        grandChild3.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        grandChild3.setBackgroundColor(Color.parseColor("#330000FF"));
        FrameLayout.LayoutParams gLp3 = new FrameLayout.LayoutParams(300, 300);
        gLp3.gravity = Gravity.CENTER;
        child3.addView(grandChild3, gLp3);

        BackdropBlurView greatGrandChild3 = new BackdropBlurView(this, "Drag Me");
        FrameLayout.LayoutParams ggLp3 = new FrameLayout.LayoutParams(150, 150);
        ggLp3.gravity = Gravity.CENTER;
        grandChild3.addView(greatGrandChild3, ggLp3);

        FrameLayout.LayoutParams pLp3 = new FrameLayout.LayoutParams(600, 600);
        pLp3.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        pLp3.topMargin = 1650;
        testLayer.addView(parent3, pLp3);

        setContentView(contentView);
    }

    private static class BackdropBlurView extends FrameLayout {
        private float mDownOffsetX;
        private float mDownOffsetY;

        BackdropBlurView(Context c, String text) {
            super(c);
            setWillNotDraw(false);

            final RenderEffect blurEffect = RenderEffect.createBlurEffect(
                    15f, 15f, Shader.TileMode.MIRROR
            );

            setBackdropRenderEffect(blurEffect);

            setOutlineProvider(new ViewOutlineProvider() {
                public void getOutline(View v, Outline outline) {
                    outline.setOval(0, 0, v.getWidth(), v.getHeight());
                }
            });
            setClipToOutline(true);

            TextView tv = new TextView(c);
            tv.setText(text);
            tv.setTextColor(Color.WHITE);
            tv.setTextSize(18f);
            tv.setGravity(Gravity.CENTER);
            addView(tv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            animate().setInterpolator(new DecelerateInterpolator(2.0f));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            canvas.drawColor(0x77000000);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mDownOffsetX = event.getRawX() - getTranslationX();
                    mDownOffsetY = event.getRawY() - getTranslationY();
                    animate().scaleX(1.2f).scaleY(1.2f).start();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    animate().scaleX(1f).scaleY(1f).start();
                    break;
                case MotionEvent.ACTION_MOVE:
                    setTranslationX(event.getRawX() - mDownOffsetX);
                    setTranslationY(event.getRawY() - mDownOffsetY);
                    break;
            }
            return true;
        }
    }
}
