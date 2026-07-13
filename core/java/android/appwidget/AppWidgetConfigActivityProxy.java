/*
 * Copyright (C) 2025 The Android Open Source Project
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

package android.appwidget;

import android.annotation.Hide;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.util.Log;

import androidx.annotation.Nullable;

/**
 * Activity to proxy config activity launches
 */
@Hide
public class AppWidgetConfigActivityProxy extends Activity {

    private static final int CONFIG_ACTIVITY_REQUEST_CODE = 1;
    private static final int DEFAULT_ICON_SIZE_PX = 128;
    private static final int MAX_ICON_SIZE_PX = 512;
    private static final String TAG = "AppWidgetConfigActivityProxy";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (savedInstanceState != null) {
            // Already started the activity, keep waiting for the result.
            return;
        }

        setResult(RESULT_CANCELED);
        Intent intent = getIntent();
        Intent target = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
        if (target == null) {
            finish();
            return;
        }

        if (target.getComponent() != null) {
            try {
                ActivityInfo targetActivityInfo =
                        getPackageManager().getActivityInfo(target.getComponent(), 0);
                if (targetActivityInfo != null) {
                    CharSequence label = targetActivityInfo.loadLabel(getPackageManager());
                    Bitmap bitmap = loadBitmapFromActivityInfo(targetActivityInfo);

                    if (label != null || bitmap != null) {
                        ActivityManager.TaskDescription.Builder builder =
                                new ActivityManager.TaskDescription.Builder();
                        if (label != null) {
                            builder.setLabel(label.toString());
                        }
                        if (bitmap != null) {
                            builder.setIcon(Icon.createWithBitmap(bitmap));
                        }

                        setTaskDescription(builder.build());
                    }
                }
            } catch (Throwable e) {
                Log.w(TAG, "Unable to set task description for widget config", e);
            }
        }

        startActivityForResultSafely(target, CONFIG_ACTIVITY_REQUEST_CODE);
    }

    @Nullable
    private Bitmap loadBitmapFromActivityInfo(ActivityInfo targetActivityInfo) {
        Drawable drawable = targetActivityInfo.loadIcon(getPackageManager());
        if (drawable == null) {
            return null;
        }
        if (drawable instanceof BitmapDrawable) {
            return ((BitmapDrawable) drawable).getBitmap();
        }
        int width = drawable.getIntrinsicWidth() > 0
                ? Math.min(drawable.getIntrinsicWidth(), MAX_ICON_SIZE_PX)
                : DEFAULT_ICON_SIZE_PX;
        int height = drawable.getIntrinsicHeight() > 0
                ? Math.min(drawable.getIntrinsicHeight(), MAX_ICON_SIZE_PX)
                : DEFAULT_ICON_SIZE_PX;
        Bitmap bitmap = Bitmap.createBitmap(
                width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
        drawable.draw(canvas);
        return bitmap;
    }

    private void startActivityForResultSafely(Intent intent, int requestCode) {
        try {
            startActivityForResult(intent, requestCode);
        } catch (ActivityNotFoundException e) {
            Log.e(TAG, "Config activity for widget not found", e);
            onActivityResult(requestCode, RESULT_CANCELED, null);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        // b/498916138 - Only pass the result code and intent extras to the config activity and
        // nothing else.
        Intent result = data != null ? new Intent().putExtras(data) : null;
        setResult(resultCode, result);
        int widgetId = getIntent().getIntExtra(
                AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        AppWidgetManager.getInstance(this).setConfigActivityComplete(widgetId);

        finish();
    }
}
