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
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.TextView;

public class RippleDrawableActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        GridView gridView = new GridView(this);
        gridView.setNumColumns(2);
        gridView.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        gridView.setHorizontalSpacing(20);
        gridView.setVerticalSpacing(20);
        gridView.setPadding(20, 20, 20, 20);
        gridView.setClipToPadding(false);
        gridView.setClipChildren(false);

        gridView.setAdapter(new RippleAdapter(this));

        setContentView(gridView);
    }

    private static class RippleAdapter extends BaseAdapter {
        private final Context mContext;
        private final Item[] mItems;

        RippleAdapter(Context context) {
            mContext = context;
            mItems = createItems();
        }

        private Item[] createItems() {
            // Semi-transparent blue
            ColorStateList rippleColor = ColorStateList.valueOf(0x800000ff);
            Drawable content = new ColorDrawable(0xffdddddd); // Light gray content

            // 1. Unmasked, No Content (Projects)
            RippleDrawable unmaskedNoContent = new RippleDrawable(rippleColor, null, null);

            // 2. Unmasked, With Content (Bounded)
            RippleDrawable unmaskedWithContent = new RippleDrawable(rippleColor, content, null);

            // 3. Masked (ColorDrawable)
            Drawable maskColor = new ColorDrawable(Color.BLACK);
            RippleDrawable maskedColor = new RippleDrawable(rippleColor, null, maskColor);

            // 4. Masked (RoundRect Shape)
            GradientDrawable maskShape = new GradientDrawable();
            maskShape.setColor(Color.BLACK);
            maskShape.setCornerRadius(50f);
            RippleDrawable maskedShape = new RippleDrawable(rippleColor, null, maskShape);

            // 5. Masked (SW Bitmap)
            Bitmap swBitmap = createBitmapMask(false);
            Drawable maskSwBitmap = new BitmapDrawable(mContext.getResources(), swBitmap);
            RippleDrawable maskedSwBitmap = new RippleDrawable(rippleColor, null, maskSwBitmap);

            // 6. Masked (HW Bitmap)
            Bitmap hwBitmap = createBitmapMask(true);
            Drawable maskHwBitmap = new BitmapDrawable(mContext.getResources(), hwBitmap);
            RippleDrawable maskedHwBitmap = new RippleDrawable(rippleColor, null, maskHwBitmap);

            // 7. Content + RoundRect Mask
            GradientDrawable maskShape2 = new GradientDrawable();
            maskShape2.setColor(Color.BLACK);
            maskShape2.setCornerRadius(80f);
            RippleDrawable maskedWithContentAndShape = new RippleDrawable(
                    rippleColor, content, maskShape2);

            return new Item[] {
                    new Item("Unmasked, No Content\n(Projects)", unmaskedNoContent),
                    new Item("Unmasked, With Content\n(Bounded)", unmaskedWithContent),
                    new Item("Masked (Color Mask)", maskedColor),
                    new Item("Masked (RoundRect Mask)", maskedShape),
                    new Item("Masked (SW Bitmap Mask)", maskedSwBitmap),
                    new Item("Masked (HW Bitmap Mask)", maskedHwBitmap),
                    new Item("Content + RoundRect Mask", maskedWithContentAndShape)
            };
        }

        private Bitmap createBitmapMask(boolean hardware) {
            int size = 200;
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(Color.BLACK);

            // Draw a circle in the middle
            canvas.drawCircle(size / 2f, size / 2f, size / 3f, paint);

            // Draw an outer ring
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(15);
            canvas.drawCircle(size / 2f, size / 2f, size / 2.2f, paint);

            if (hardware) {
                return bitmap.copy(Bitmap.Config.HARDWARE, false);
            }
            return bitmap;
        }

        @Override
        public int getCount() {
            return mItems.length;
        }

        @Override
        public Object getItem(int position) {
            return mItems[position];
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            TextView textView;
            if (convertView == null) {
                textView = new TextView(mContext);
                textView.setLayoutParams(new GridView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 300));
                textView.setGravity(Gravity.CENTER);
                textView.setTextColor(Color.BLACK);
                textView.setClickable(true);
                // Try to ensure parent doesn't clip
                if (parent instanceof ViewGroup) {
                    ((ViewGroup) parent).setClipChildren(false);
                    ((ViewGroup) parent).setClipToPadding(false);
                }
            } else {
                textView = (TextView) convertView;
            }

            Item item = mItems[position];
            textView.setText(item.mName);
            textView.setBackground(item.mDrawable);

            return textView;
        }
    }

    private static class Item {
        final String mName;
        final Drawable mDrawable;

        Item(String name, Drawable drawable) {
            mName = name;
            mDrawable = drawable;
        }
    }
}
