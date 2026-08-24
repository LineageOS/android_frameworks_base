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

package com.android.wm.shell.common;

import static com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_DESKTOP_MODE;

import android.annotation.NonNull;
import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.SparseArray;
import android.view.ContextThemeWrapper;
import android.view.PointerIcon;

import androidx.annotation.VisibleForTesting;

import com.android.internal.protolog.ProtoLog;
import com.android.window.flags.Flags;

/**
 * Manager for custom {@link PointerIcon}s that supports system theming and scaling.
 * It listens for pointer settings changes and manages a cache of themed icons.
 */
public class ThemedCustomPointerIconManager {
    private static final String TAG = "ThemedCustomPointerIconManager";
    private final Context mContext;
    private final Handler mHandler;
    private final SparseArray<PointerIcon> mCustomPointerIconCache = new SparseArray<>(4);

    /**
     * Observer that watches for changes to the system settings of pointer icons (scale,
     * fill style and stroke style) and clears the icon cache when they change.
     */
    private final ContentObserver mSettingsObserver;

    private float mPointerScale = 1f;
    private int mPointerFillStyle;
    private int mPointerStrokeStyle;

    public ThemedCustomPointerIconManager(@NonNull Context context, @NonNull Handler handler) {
        mContext = context;
        mHandler = handler;
        mSettingsObserver = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange) {
                ProtoLog.v(WM_SHELL_DESKTOP_MODE,
                        "%s: Pointer settings changed, clearing cache", TAG);
                // Refresh the settings and clear the cache when system settings change.
                updateSettingsValue();
                mCustomPointerIconCache.clear();
            }
        };
        mContext.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.POINTER_SCALE),
                /* notifyForDescendants= */ false, mSettingsObserver, UserHandle.USER_ALL);
        mContext.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.POINTER_FILL_STYLE),
                /* notifyForDescendants= */ false, mSettingsObserver, UserHandle.USER_ALL);
        mContext.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.POINTER_STROKE_STYLE),
                /* notifyForDescendants= */ false, mSettingsObserver, UserHandle.USER_ALL);
        updateSettingsValue();
    }

    /**
     * Updates the cached pointer settings from {@link Settings.System}.
     */
    private void updateSettingsValue() {
        if (!Flags.enableNoResizeCursor() && !Flags.enablePipNoResizeCursor()) {
            return;
        }

        mPointerScale = Settings.System.getFloatForUser(mContext.getContentResolver(),
                Settings.System.POINTER_SCALE, 1f, UserHandle.USER_CURRENT);
        mPointerFillStyle = Settings.System.getIntForUser(mContext.getContentResolver(),
                Settings.System.POINTER_FILL_STYLE, 0, UserHandle.USER_CURRENT);
        mPointerStrokeStyle = Settings.System.getIntForUser(mContext.getContentResolver(),
                Settings.System.POINTER_STROKE_STYLE, 0, UserHandle.USER_CURRENT);
        ProtoLog.v(WM_SHELL_DESKTOP_MODE,
                "%s: Pointer settings updated: scale=%f, fillStyle=%d, strokeStyle=%d",
                TAG, mPointerScale, mPointerFillStyle, mPointerStrokeStyle);
    }

    /**
     * Generates a themed and scaled {@link PointerIcon} from the given vector resource.
     *
     * @param vectorResId the resource ID of the vector drawable.
     * @return the themed and scaled {@link PointerIcon}.
     */
    @NonNull
    public PointerIcon getThemedPointerIcon(int vectorResId) {
        PointerIcon icon = mCustomPointerIconCache.get(vectorResId);
        if (icon != null) {
            return icon;
        }

        ProtoLog.v(WM_SHELL_DESKTOP_MODE,
                "%s: Generating themed pointer icon for resId %d", TAG, vectorResId);
        int fillStyleResId = PointerIcon.vectorFillStyleToResource(mPointerFillStyle);
        int strokeStyleResId = PointerIcon.vectorStrokeStyleToResource(mPointerStrokeStyle);

        // Create a themed context to apply pointer icon styles.
        final Context themedContext = new ContextThemeWrapper(mContext,
                mContext.getTheme());
        themedContext.getTheme().applyStyle(fillStyleResId, /* force= */ true);
        themedContext.getTheme().applyStyle(strokeStyleResId, /* force= */ true);

        Drawable drawable;
        try (android.content.res.XmlResourceParser parser =
                     themedContext.getResources().getXml(vectorResId)) {
            drawable = Drawable.createFromXml(themedContext.getResources(), parser,
                    themedContext.getTheme());
        } catch (Exception e) {
            ProtoLog.e(WM_SHELL_DESKTOP_MODE, "%s: Failed to load drawable from XML: %d",
                    TAG, vectorResId);
            // Fallback to cached version if XML loading fails
            drawable = themedContext.getResources().getDrawable(vectorResId,
                    themedContext.getTheme());
        }
        final int width = (int) (drawable.getIntrinsicWidth() * mPointerScale);
        final int height = (int) (drawable.getIntrinsicHeight() * mPointerScale);

        // Draw the vector into a bitmap with the applied scale.
        final Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        drawable.setBounds(0, 0, width, height);
        drawable.draw(canvas);

        // Hotspot is at the center of the icon.
        final float hotSpotX = width / 2.0f;
        final float hotSpotY = height / 2.0f;

        icon = PointerIcon.create(bitmap, hotSpotX, hotSpotY);
        mCustomPointerIconCache.put(vectorResId, icon);
        return icon;
    }

    /**
     * Returns whether the custom pointer icon cache is empty.
     */
    @VisibleForTesting
    public boolean isCacheEmpty() {
        return mCustomPointerIconCache.size() == 0;
    }

    /**
     * Disposes of the manager by unregistering the settings observer and clearing the
     * icon cache.
     */
    public void dispose() {
        ProtoLog.d(WM_SHELL_DESKTOP_MODE, "%s: Disposing ThemedCustomPointerIconManager",
                TAG);
        mContext.getContentResolver().unregisterContentObserver(mSettingsObserver);
        mCustomPointerIconCache.clear();
    }
}
